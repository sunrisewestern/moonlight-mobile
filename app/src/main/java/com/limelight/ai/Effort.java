package com.limelight.ai;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How much a model thinks before it answers. Models accept different levels under different names, so a level
 * that a model does not know becomes the nearest one that it knows.
 */
enum Effort {
    /** Whatever the model does without being told. */
    standard,
    off, minimal, low, medium, high, xhigh, max;

    private static final Pattern GPT = Pattern.compile("gpt-(\\d+)(?:\\.(\\d+))?");
    private static final Pattern CLAUDE = Pattern.compile("claude-(fable|mythos|opus|sonnet|haiku)-(\\d{1,2})(?:[-.](\\d{1,2}))?(?!\\d)");
    private static final Pattern OLD_CLAUDE = Pattern.compile("claude-(\\d)-(\\d)-(opus|sonnet|haiku)");
    private static final Pattern GEMINI = Pattern.compile("gemini-(\\d+)(?:\\.(\\d+))?");

    /** The levels that a model accepts, without {@link #standard}. */
    static List<Effort> of(Provider.Protocol protocol, String model) {
        switch (protocol) {
            case anthropic:
                return ofClaude(model);
            case gemini:
                return ofGemini(model);
            case chatgpt:
                List<Effort> levels = new ArrayList<>(ofOpenAi(model));
                levels.remove(off);
                return levels;
            default:
                return ofOpenAi(model);
        }
    }

    Effort in(Provider.Protocol protocol, String model) {
        List<Effort> supported = of(protocol, model);
        if (this == standard || supported.contains(this)) {
            return this;
        }
        Effort best = standard;
        int bestDistance = Integer.MAX_VALUE;
        for (Effort level : supported) {
            // Of two that are equally far away, the lower one is cheaper
            int distance = Math.abs(level.ordinal() - ordinal()) * 2 + (level.ordinal() > ordinal() ? 1 : 0);
            if (level != off && distance < bestDistance) {
                best = level;
                bestDistance = distance;
            }
        }
        return best;
    }

    private static int version(Matcher matcher, int group) {
        String minor = matcher.group(group + 1);
        return Integer.parseInt(matcher.group(group)) * 10 + (minor == null ? 0 : Integer.parseInt(minor));
    }

    private static String name(String model) {
        String name = model.toLowerCase(Locale.ROOT);
        return name.substring(name.lastIndexOf('/') + 1);
    }

    // OpenAI and compatible services

    private static List<Effort> ofOpenAi(String model) {
        String name = name(model);
        Matcher gpt = GPT.matcher(name);
        if (gpt.find()) {
            int version = version(gpt, 1);
            return version < 50 ? Collections.emptyList()
                    : version == 50 ? name.contains("codex") ? Arrays.asList(low, medium, high) : Arrays.asList(minimal, low, medium, high)
                    : version == 51 && !name.contains("codex-max") ? Arrays.asList(off, low, medium, high)
                    : Arrays.asList(off, low, medium, high, xhigh);
        }
        return name.matches("o\\d.*") ? Arrays.asList(low, medium, high) : new ArrayList<>(EnumSet.range(off, max));
    }

    /** The value for OpenAI's interfaces, or null to leave it out. */
    static String openAi(Provider provider) {
        Effort level = provider.effort.in(provider.protocol, provider.model);
        if (level == off) {
            // Others may not know this value
            return GPT.matcher(name(provider.model)).find() || name(provider.model).contains("gemini") ? "none" : null;
        }
        return level == standard ? null : level.name();
    }

    // Claude

    /** The version, such as 47 for 4.7, or 0 if this is no Claude model. */
    private static int claudeVersion(String model) {
        Matcher matcher = CLAUDE.matcher(name(model));
        if (matcher.find()) {
            return version(matcher, 2);
        }
        matcher = OLD_CLAUDE.matcher(name(model));
        return matcher.find() ? version(matcher, 1) : 0;
    }

    private static boolean isFable(String model) {
        return name(model).contains("claude-fable") || name(model).contains("claude-mythos");
    }

    /** Since version 4.6, Claude decides itself how long it thinks. Before, it needs a number of tokens. */
    private static boolean usesBudget(String model) {
        return !isFable(model) && claudeVersion(model) < 46;
    }

    private static List<Effort> ofClaude(String model) {
        int version = claudeVersion(model);
        return usesBudget(model) ? Arrays.asList(off, low, medium, high)
                : isFable(model) || version >= 55 ? Arrays.asList(low, medium, high, xhigh, max) // these always think
                : version == 46 ? Arrays.asList(off, low, medium, high, max) : Arrays.asList(off, low, medium, high, xhigh, max);
    }

    /** The longest answer to ask for. */
    static int claudeTokens(String model) {
        return isFable(model) || claudeVersion(model) >= 45 ? 32000 : 8192;
    }

    static void addToClaude(Provider provider, JsonObject request) {
        Effort level = provider.effort.in(provider.protocol, provider.model);
        if (level == standard || (level == off && usesBudget(provider.model))) {
            return;
        }
        JsonObject thinking = new JsonObject();
        if (usesBudget(provider.model)) {
            thinking.addProperty("type", "enabled");
            thinking.addProperty("budget_tokens", Math.min(level == low ? 2048 : level == high ? 16384 : 8192,
                    claudeTokens(provider.model) / 2));
        } else if (level == off) {
            thinking.addProperty("type", "disabled");
        } else {
            thinking.addProperty("type", "adaptive");
            JsonObject config = new JsonObject();
            config.addProperty("effort", level.name());
            request.add("output_config", config);
        }
        request.add("thinking", thinking);
    }

    // Gemini

    private static int geminiVersion(String model) {
        Matcher matcher = GEMINI.matcher(name(model));
        return matcher.find() ? version(matcher, 1) : 0;
    }

    private static List<Effort> ofGemini(String model) {
        int version = geminiVersion(model);
        boolean pro = name(model).contains("pro");
        return version == 0 ? Arrays.asList(off, low, medium, high)
                : version < 25 ? Collections.emptyList()
                : version < 30 ? pro ? Arrays.asList(low, medium, high, max) : Arrays.asList(off, low, medium, high, max)
                : version == 30 && pro ? Arrays.asList(low, high)
                : Arrays.asList(low, medium, high);
    }

    /** The configuration of a request, or null to leave it out. */
    static JsonObject gemini(Provider provider) {
        Effort level = provider.effort.in(provider.protocol, provider.model);
        if (level == standard) {
            return null;
        }
        JsonObject config = new JsonObject();
        if (geminiVersion(provider.model) >= 30) {
            config.addProperty("thinkingLevel", level.name().toUpperCase(Locale.ROOT));
        } else {
            config.addProperty("thinkingBudget", level == off ? 0 : level == low ? 1024 : level == medium ? 8192
                    : level == high ? 16384 : 24576);
        }
        return config;
    }
}
