package com.limelight.ai;

import androidx.annotation.Nullable;

import com.google.gson.JsonObject;

/** Separates what a model says from the changes that it proposes in a block of JSON. */
final class Answer {
    private static final String FENCE = "```";

    /** What the user sees. */
    final String text;
    /** The proposed changes or null. */
    @Nullable
    final JsonObject changes;
    /** If there is a block that cannot be read. */
    final boolean damaged;

    private Answer(String text, @Nullable JsonObject changes, boolean damaged) {
        this.text = text;
        this.changes = changes;
        this.damaged = damaged;
    }

    /** The place where the block with the changes starts, or -1. The end of the answer may still be missing. */
    private static int findBlock(String answer) {
        for (int start = answer.indexOf(FENCE); start >= 0; start = answer.indexOf(FENCE, start + FENCE.length())) {
            String rest = answer.substring(start + FENCE.length());
            String content = rest.replaceFirst("^[a-zA-Z]*\\s*", "");
            if (content.startsWith("{") || content.isEmpty()) {
                return start;
            }
            int end = answer.indexOf(FENCE, start + FENCE.length()); // some other block
            if (end < 0) {
                return -1;
            }
            start = end;
        }
        return -1;
    }

    /** What can be shown while the answer is still arriving. */
    static String preview(String answer) {
        int start = findBlock(answer);
        return (start < 0 ? answer : answer.substring(0, start)).trim();
    }

    static boolean hasBlock(String answer) {
        return findBlock(answer) >= 0;
    }

    static Answer parse(String answer) {
        int start = findBlock(answer);
        if (start < 0) {
            // Some models forget the marks around the block
            String all = answer.trim();
            JsonObject changes = all.startsWith("{") ? AiClient.object(AiClient.parse(all)) : null;
            return new Answer(changes == null ? all : "", changes, false);
        }
        int content = answer.indexOf('{', start);
        int end = answer.indexOf(FENCE, start + FENCE.length());
        String after = end < 0 ? "" : answer.substring(end + FENCE.length()).trim();
        String text = (answer.substring(0, start).trim() + "\n\n" + after).trim();
        JsonObject changes = content < 0 || (end >= 0 && end < content) ? null
                : AiClient.object(AiClient.parse(answer.substring(content, end < 0 ? answer.length() : end)));
        return new Answer(text, changes, changes == null);
    }
}
