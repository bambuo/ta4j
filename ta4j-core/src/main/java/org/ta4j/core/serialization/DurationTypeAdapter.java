/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.serialization;

import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.time.Duration;

/**
 * Custom Gson TypeAdapter，用于序列化和反序列化 {@link Duration} 对象。它将 Duration 格式转换为
 * ISO-8601 字符串表示（例如，“PT1H30M”），并能够反序列化回原始格式。
 *
 * @since 0.19
 */
public class DurationTypeAdapter extends TypeAdapter<Duration> {

    @Override
    public void write(JsonWriter out, Duration value) throws IOException {
        if (value == null) {
            out.nullValue();
        } else {
            out.value(value.toString());
        }
    }

    @Override
    public Duration read(JsonReader in) throws IOException {
        if (in.peek() == com.google.gson.stream.JsonToken.NULL) {
            in.nextNull();
            return null;
        }
        String durationString = in.nextString();
        return Duration.parse(durationString);
    }
}
