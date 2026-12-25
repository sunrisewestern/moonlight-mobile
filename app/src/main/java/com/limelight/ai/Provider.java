package com.limelight.ai;

import java.util.UUID;

import okhttp3.HttpUrl;

/** An AI service that the user has set up. Its key is kept separately, see {@link Providers}. */
public final class Provider {
    /** How a service is talked to. Most services understand the one of OpenAI. */
    public enum Protocol { openai, anthropic, gemini, chatgpt }

    /** The usual settings of a service. */
    static final class Preset {
        final String name;
        final Protocol protocol;
        final String url;
        final String model;
        final boolean needsKey;

        private Preset(String name, Protocol protocol, String url, String model, boolean needsKey) {
            this.name = name;
            this.protocol = protocol;
            this.url = url;
            this.model = model;
            this.needsKey = needsKey;
        }
    }

    static final Preset[] PRESETS = {
            new Preset("Anthropic Claude", Protocol.anthropic, "https://api.anthropic.com", "claude-opus-5-6", true),
            new Preset("OpenAI", Protocol.openai, "https://api.openai.com/v1", "", true),
            new Preset("Google Gemini", Protocol.gemini, "https://generativelanguage.googleapis.com", "gemini-2.5-flash", true),
            new Preset("DeepSeek", Protocol.openai, "https://api.deepseek.com/v1", "deepseek-chat", true),
            new Preset("Qwen", Protocol.openai, "https://dashscope.aliyuncs.com/compatible-mode/v1", "", true),
            new Preset("Kimi", Protocol.openai, "https://api.moonshot.cn/v1", "", true),
            new Preset("GLM", Protocol.openai, "https://open.bigmodel.cn/api/paas/v4", "", true),
            new Preset("SiliconFlow", Protocol.openai, "https://api.siliconflow.cn/v1", "", true),
            new Preset("OpenRouter", Protocol.openai, "https://openrouter.ai/api/v1", "", true),
            new Preset("Groq", Protocol.openai, "https://api.groq.com/openai/v1", "", true),
            new Preset("xAI", Protocol.openai, "https://api.x.ai/v1", "", true),
            new Preset("Mistral", Protocol.openai, "https://api.mistral.ai/v1", "", true),
            new Preset("ChatGPT", Protocol.chatgpt, ChatGptLogin.API, "", false),
            new Preset("Ollama", Protocol.openai, "http://192.168.1.10:11434/v1", "", false),
            new Preset("LM Studio", Protocol.openai, "http://192.168.1.10:1234/v1", "", false),
    };

    String id = UUID.randomUUID().toString().substring(0, 8);
    String name = "";
    Protocol protocol = Protocol.openai;
    String url = "https://";
    String model = "";
    Effort effort = Effort.standard;

    static Provider of(Preset preset) {
        Provider provider = new Provider();
        provider.name = preset.name;
        provider.protocol = preset.protocol;
        provider.url = preset.url;
        provider.model = preset.model;
        return provider;
    }

    Provider copy() {
        Provider copy = new Provider();
        copy.id = id;
        copy.name = name;
        copy.protocol = protocol;
        copy.url = url;
        copy.model = model;
        copy.effort = effort;
        return copy;
    }

    /** Repairs what a damaged backup may contain. */
    Provider sanitized() {
        if (id == null || id.isEmpty()) id = UUID.randomUUID().toString().substring(0, 8);
        if (name == null) name = "";
        if (protocol == null) protocol = Protocol.openai;
        if (url == null) url = "";
        if (model == null) model = "";
        if (effort == null) effort = Effort.standard;
        return this;
    }

    /** The address without what people copy along with it. */
    String base() {
        return url.trim().replaceAll("(/chat/completions|/images/generations|/v1/messages|/)+$", "");
    }

    /** Whether the address belongs to a service whose requests differ from those of others. */
    boolean isAt(String domain) {
        HttpUrl address = HttpUrl.parse(base());
        return address != null && (address.host().equals(domain) || address.host().endsWith("." + domain));
    }

    /** Whether there is a way to ask this service for pictures. It still depends on its models. */
    boolean canPaint() {
        return protocol != Protocol.anthropic;
    }
}
