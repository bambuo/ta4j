/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.replay;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

import org.jfree.chart.JFreeChart;

import ta4jexamples.charting.replay.ReplaySession.TimelineEntry;
import ta4jexamples.charting.workflow.ChartWorkflow;

/**
 * 逐条重放由研究运行记录的艾略特状态，一次一条。
 *
 * <p>
 * 该工具会读取 {@code elliott-research-run/1} 目录中的数据（参见 {@code ta4j-core/README.md}
 * 中的艾略特研究部分），打开位于 {@code comparisons.csv} 键后的记录，并在每个记录的时间点上显示可识别的信息：
 * 已确认的枢轴点，每个保留的候选者及其规则结果，以及每个枢轴点被确认时的 K 线。它不会重新计算计数，也不会获取数据或写入运行目录。
 *
 * <pre>
 * ElliottReplayInspector &lt;runDir&gt; --key &lt;comparison key&gt;
 *     [--at &lt;bar index|ISO instant&gt;] [--candidate &lt;key|#&gt;]
 *     [--window N] [--overlay-cap N] [--trace real|selected-null-member]
 *     [--commands "next;tnext;seek 120;export"] [--out dir]
 *     [--interactive] [--display]
 * </pre>
 *
 * 命令：{@code seek <bar|instant>}, {@code next}/{@code prev}（相邻的记录 K
 * 线），{@code tnext}/{@code tprev}（记录状态发生变化的下一个/上一根 K
 * 线），{@code candidates}，{@code select <key|#>}，{@code follow <key>}（在 K
 * 线之间保持选中状态），{@code clear}，{@code history [key]}，{@code show}，{@code export}，{@code help}，{@code quit}。
 *
 * @since 0.27.1
 */
public final class ElliottReplayInspector {

    private static final String USAGE = """
            usage: ElliottReplayInspector <runDir> --key <comparison key> [--at <bar|instant>] [--candidate <key|#>]
                   [--window N] [--overlay-cap N] [--trace real|selected-null-member]
                   [--commands "next;tnext;seek 120;export"] [--out dir] [--interactive] [--display]
            commands: seek <bar|instant> | next | prev | tnext | tprev | candidates | select <key|#> | follow <key>
                      clear | history [key] | show | export | help | quit
            """;

    private final PrintStream out;
    private final Path outDirectory;
    private final boolean display;
    private final ReplaySession session;
    private ReplayFrame current;

    private ElliottReplayInspector(final PrintStream out, final Path outDirectory, final boolean display,
            final ReplaySession session) {
        this.out = out;
        this.outDirectory = outDirectory;
        this.display = display;
        this.session = session;
    }

    /**
     * 命令行输入点。
     *
     * @param args 查看类文档
     */
    public static void main(final String[] args) {
        final int status = run(args, System.in, System.out, System.err);
        if (status != 0) {
            System.exit(status);
        }
    }

    /**
     * 以明确的流运行检查器。
     *
     * @param args 命令行参数
     * @param in   以 {@code --interactive} 模式进行流式读取
     * @param out  接收证据文本和命令结果
     * @param err  接收使用信息和错误信息
     * @return {@code 0} 表示成功，{@code 1} 表示使用错误，{@code 2} 表示工具或命令无效
     */
    public static int run(final String[] args, final InputStream in, final PrintStream out, final PrintStream err) {
        final Options options;
        try {
            options = Options.parse(args);
        } catch (IllegalArgumentException e) {
            err.println(e.getMessage());
            err.print(USAGE);
            return 1;
        }
        try {
            final ReplayArtifact artifact = ReplayArtifact.open(options.runDirectory);
            final ReplaySession session = ReplaySession.open(artifact, options.key, options.traceMode, options.window,
                    options.overlayCap);
            final ElliottReplayInspector inspector = new ElliottReplayInspector(out, options.outDirectory,
                    options.display, session);
            inspector.start(options);
            for (final String command : options.commands) {
                if (!inspector.execute(command)) {
                    return 0;
                }
            }
            if (options.interactive) {
                inspector.interact(in, err);
            } else if (options.exportFinal
                    && (options.commands.isEmpty() || !"export".equals(options.commands.getLast()))) {
                inspector.export();
            }
            return 0;
        } catch (ReplayArtifactException e) {
            err.println("replay: " + e.getMessage());
            return 2;
        }
    }

    private void start(final Options options) {
        out.println("Replaying " + session.row().key());
        out.println("  run " + session.artifact().directory() + "  trace " + session.traceFile() + "  records "
                + session.recordCount() + "  as-of " + session.firstAsOf() + ".." + session.lastAsOf());
        out.println("  dataset " + session.dataset().id() + " (" + session.dataset().asset() + ")  window "
                + session.window() + " bars  overlay cap " + session.overlayCap());
        out.println("  " + session.comparisonEvidence());
        if (options.at != null) {
            current = seekTo(options.at);
        } else {
            current = session.frame();
        }
        if (!options.candidate.isEmpty()) {
            current = isNumber(options.candidate) ? session.select(options.candidate) : follow(options.candidate);
        }
        out.print(ReplayEvidenceText.render(current));
    }

    private ReplayFrame follow(final String key) {
        return session.follow(key);
    }

    private ReplayFrame seekTo(final String target) {
        return isNumber(target) ? session.seek(barIndex(target)) : session.seek(parseInstant(target));
    }

    private static int barIndex(final String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new ReplayArtifactException("bar index '" + value + "' is not a supported integer", e);
        }
    }

    private void interact(final InputStream in, final PrintStream err) {
        out.println("commands: seek <bar|instant> | next | prev | tnext | tprev | candidates | select <key|#> | "
                + "follow <key> | clear | history [key] | show | export | help | quit");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                try {
                    if (!execute(line)) {
                        return;
                    }
                } catch (ReplayArtifactException e) {
                    err.println("replay: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            throw new ReplayArtifactException("cannot read commands: " + e.getMessage(), e);
        }
    }

    /** @return {@code false} 表示会话应结束的时间。 */
    private boolean execute(final String line) {
        final String trimmed = line.trim();
        if (trimmed.isEmpty()) {
            return true;
        }
        final String[] parts = trimmed.split("\\s+", 2);
        final String argument = parts.length > 1 ? parts[1].trim() : "";
        switch (parts[0]) {
        case "seek" -> {
            require(argument, "seek <bar index|ISO instant>");
            move(seekTo(argument));
        }
        case "next" -> move(session.stepBar(1));
        case "prev" -> move(session.stepBar(-1));
        case "tnext" -> move(session.stepTransition(1));
        case "tprev" -> move(session.stepTransition(-1));
        case "select" -> {
            require(argument, "select <candidate key|#>");
            move(session.select(argument));
        }
        case "follow" -> {
            require(argument, "follow <candidate key>");
            move(session.follow(argument));
        }
        case "clear" -> move(session.clearSelection());
        case "candidates" -> candidates();
        case "history" -> history(argument);
        case "show" -> out.print(ReplayEvidenceText.render(current));
        case "export" -> export();
        case "help" -> out.print(USAGE);
        case "quit", "exit" -> {
            return false;
        }
        default -> throw new ReplayArtifactException("unknown command '" + parts[0] + "'; type help");
        }
        return true;
    }

    private void move(final ReplayFrame frame) {
        current = frame;
        out.print(ReplayEvidenceText.render(current));
    }

    private void candidates() {
        out.println("candidates at bar " + current.cursor() + " (" + current.candidates().size() + " retained, "
                + current.overlayed() + " drawn, cap " + current.overlayCap() + ")");
        for (final ReplayFrame.Candidate candidate : current.candidates()) {
            out.println("  #" + (candidate.ordinal() + 1) + (candidate.selected() ? " * " : "   ")
                    + candidate.candidateKey() + " " + candidate.direction() + " version " + candidate.version()
                    + (candidate.overlayed() ? "" : " [not drawn]"));
        }
        if (!current.selectedCandidate().isEmpty() && current.candidate(current.selectedCandidate()).isEmpty()) {
            out.println("  selected " + current.selectedCandidate() + " is not retained at this bar");
        }
    }

    private void history(final String argument) {
        final String key = argument.isEmpty() ? current.selectedCandidate() : argument;
        if (key.isEmpty()) {
            throw new ReplayArtifactException(
                    "history needs a candidate key: select one first or pass `history <key>`");
        }
        final List<TimelineEntry> timeline = session.candidateTimeline(key);
        final int truncatedBefore = session.timelineStartAsOf();
        out.println("history of " + key + " up to bar " + current.cursor() + " (" + timeline.size() + " change(s)):");
        if (truncatedBefore >= 0) {
            out.println("  (earlier history before bar " + truncatedBefore + " is not inspected: only the latest "
                    + ReplaySession.TIMELINE_LOOKBACK + " records are scanned)");
        }
        for (final TimelineEntry entry : timeline) {
            out.println("  bar " + entry.asOfIndex() + (entry.present() ? " version " + entry.version() : " absent"));
        }
    }

    /**
     * 将当前帧的 JSON、文本和图像写入输出目录。
     */
    private void export() {
        final Path directory = resolveOutputDirectory();
        final String stem = "frame-" + current.cursor();
        final Path json = directory.resolve(stem + ".json");
        final Path text = directory.resolve(stem + ".txt");
        final Path image = directory.resolve(stem + ".jpg");
        rejectLinkedDestinations(json, text, image);
        try {
            Files.createDirectories(directory);
            writeFresh(json, current.toSemanticJson());
            writeFresh(text, ReplayEvidenceText.render(current));
            final ReplayChartModel model = ReplayChartModel.of(current, session.bars());
            final ChartWorkflow workflow = new ChartWorkflow();
            final JFreeChart chart = ReplayFrameRenderer.chart(workflow, model);
            writeFresh(image, chart);
            out.println("exported " + json + ", " + text.getFileName() + ", " + image.getFileName());
            if (display) {
                workflow.displayChart(chart, model.title());
            }
        } catch (IOException e) {
            throw new ReplayArtifactException("cannot write to " + directory + ": " + e.getMessage(), e);
        }
    }

    /**
     * 将 {@code --out} 解析为框架文件实际存放的目录，遵循所有符号链接，并遵循文件系统的处理方式；而 {@code ..}
     * 则按照文件系统的方式进行处理，同时拒绝那些位于重放运行过程中的目录。返回的路径是实际写入的路径，因此检查完全涵盖了所有被创建的文件。
     */
    private Path resolveOutputDirectory() {
        try {
            final Path run = session.artifact().directory().toRealPath();
            final Path target = realPathThroughExistingAncestor(outDirectory.toAbsolutePath());
            if (target.startsWith(run)) {
                throw new ReplayArtifactException("--out " + outDirectory + " is the replayed run directory " + run
                        + " or lies inside it; choose another output directory so the evidence bundle stays unchanged");
            }
            return target;
        } catch (IOException e) {
            throw new ReplayArtifactException("cannot resolve --out " + outDirectory + ": " + e.getMessage(), e);
        }
    }

    /**
     * 拒绝通过已经存在于目标文件中的符号链接进行写入：写入操作将替换该链接所指向的内容，而该内容可能是重放运行的记录文件。
     */
    private static void rejectLinkedDestinations(final Path... destinations) {
        for (final Path destination : destinations) {
            if (Files.isSymbolicLink(destination)) {
                throw new ReplayArtifactException("export destination " + destination
                        + " is a symbolic link; replay never writes through links, so remove it or choose another --out directory");
            }
        }
    }

    /**
     * 将 {@code content}
     * 写入到新创建的目标位置。首先会删除现有的文件，以便在与重放运行的文件内容共享的目标位置处建立硬链接，而不是直接截断该文件。该操作是独占式的，因此在删除后建立的符号链接在导出时失败，而不是正常写入。
     */
    static void writeFresh(final Path destination, final String content) throws IOException {
        Files.deleteIfExists(destination);
        Files.writeString(destination, content, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE);
    }

    /** {@link #writeFresh(Path, String)} 的 JPEG 对应项。 */
    static void writeFresh(final Path destination, final JFreeChart chart) throws IOException {
        Files.deleteIfExists(destination);
        try (final var output = Files.newOutputStream(destination, StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE)) {
            ReplayFrameRenderer.jpeg(chart, output);
        }
    }

    /**
     * 返回 {@code path}，同时解析其最长现有前缀的所有符号链接，接着是尚未存在的组件。{@code path}
     * 在解析之前不得被规范化：{@code ..} 在符号链接脱离其目标后，仍保留在存储该链接的目录中。
     */
    private static Path realPathThroughExistingAncestor(final Path path) throws IOException {
        Path existing = path;
        while (existing != null && !Files.exists(existing)) {
            existing = existing.getParent();
        }
        if (existing == null) {
            return path;
        }
        return existing.toRealPath().resolve(existing.relativize(path)).normalize();
    }

    private static void require(final String argument, final String usage) {
        if (argument.isEmpty()) {
            throw new ReplayArtifactException("usage: " + usage);
        }
    }

    private static boolean isNumber(final String value) {
        return value.matches("\\d{1,9}");
    }

    private static Instant parseInstant(final String value) {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            throw new ReplayArtifactException(
                    "'" + value + "' is neither a bar index nor an ISO-8601 instant like 2020-03-27T00:00:00Z");
        }
    }

    /** 解析的命令行。 */
    private static final class Options {
        private Path runDirectory;
        private String key;
        private String at;
        private String candidate = "";
        private int window = ReplaySession.DEFAULT_WINDOW;
        private int overlayCap = ReplaySession.DEFAULT_OVERLAY_CAP;
        private String traceMode = ReplayArtifact.TRACE_MODE_REAL;
        private final List<String> commands = new ArrayList<>();
        private Path outDirectory = Path.of("target", "elliott-replay");
        private boolean outGiven;
        private boolean interactive;
        private boolean display;
        private boolean exportFinal;

        static Options parse(final String[] args) {
            final Options options = new Options();
            for (int i = 0; i < args.length; i++) {
                final String arg = args[i];
                switch (arg) {
                case "--key" -> options.key = value(args, ++i, arg);
                case "--at" -> options.at = value(args, ++i, arg);
                case "--candidate" -> options.candidate = value(args, ++i, arg);
                case "--window" -> options.window = integer(value(args, ++i, arg), arg);
                case "--overlay-cap" -> options.overlayCap = integer(value(args, ++i, arg), arg);
                case "--trace" -> options.traceMode = value(args, ++i, arg);
                case "--commands" -> {
                    for (final String command : value(args, ++i, arg).split(";")) {
                        if (!command.isBlank()) {
                            options.commands.add(command.trim());
                        }
                    }
                }
                case "--out" -> {
                    options.outDirectory = Path.of(value(args, ++i, arg));
                    options.outGiven = true;
                    options.exportFinal = true;
                }
                case "--interactive" -> options.interactive = true;
                case "--display" -> options.display = true;
                default -> {
                    if (arg.startsWith("--") || options.runDirectory != null) {
                        throw new IllegalArgumentException("unknown or unexpected argument '" + arg + "'");
                    }
                    options.runDirectory = Path.of(arg);
                }
                }
            }
            if (options.runDirectory == null) {
                throw new IllegalArgumentException("missing <runDir>");
            }
            if (options.key == null) {
                throw new IllegalArgumentException("missing --key <comparison key> (see comparisons.csv in the run)");
            }
            if (!ReplayArtifact.TRACE_MODE_REAL.equals(options.traceMode)
                    && !ReplayArtifact.TRACE_MODE_NULL_MEMBER.equals(options.traceMode)) {
                throw new IllegalArgumentException("--trace must be real or selected-null-member");
            }
            if (options.display && !options.outGiven && !options.interactive) {
                options.exportFinal = true;
            }
            return options;
        }

        private static String value(final String[] args, final int index, final String flag) {
            if (index >= args.length) {
                throw new IllegalArgumentException(flag + " needs a value");
            }
            return args[index];
        }

        private static int integer(final String value, final String flag) {
            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(flag + " needs an integer, got '" + value + "'");
            }
        }
    }
}
