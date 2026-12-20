/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.replay;

/**
 * 当研究成果无法支持重放时，此消息会被触发。该消息总会注明造成问题的路径或模式以及重放路径，因为重放永远不会替代实时或重新计算的数据。
 */
final class ReplayArtifactException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    ReplayArtifactException(final String message) {
        super(message);
    }

    ReplayArtifactException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
