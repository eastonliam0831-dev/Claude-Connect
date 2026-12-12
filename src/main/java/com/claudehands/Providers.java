package com.claudehands;

import java.util.List;

/** Every AI service the mod can talk to. All except Claude use the OpenAI "chat completions" format. */
public class Providers {
    public record P(String id, String name, String url, String model, boolean claude, boolean free,
                    int accent, int accent2, int bg, String signup, String note) {}

    public static final List<P> ALL = List.of(
        new P("gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", "gemini-flash-latest", false, true,
              0xFF4C8DF6, 0xFFB36BFF, 0xFF0A1020, "aistudio.google.com/apikey", "Free tier, no card needed (rate limited)."),
        new P("groq", "Groq", "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile", false, true,
              0xFFFF6A3D, 0xFFFFC04C, 0xFF160C0A, "console.groq.com/keys", "Free tier, no card needed (rate limited)."),
        new P("openrouter", "OpenRouter", "https://openrouter.ai/api/v1/chat/completions", "meta-llama/llama-3.3-70b-instruct:free", false, true,
              0xFF4EE6B0, 0xFF38BDF8, 0xFF08150F, "openrouter.ai/keys", "Free models only: keep :free at the end of the model name."),
        new P("gpt", "GPT", "https://api.openai.com/v1/chat/completions", "gpt-5-mini", false, false,
              0xFF10C79A, 0xFFB4F0DC, 0xFF07130F, "platform.openai.com/api-keys", "Paid only: OpenAI has no free API tier."),
        new P("grok", "Grok", "https://api.x.ai/v1/chat/completions", "grok-4.7", false, false,
              0xFFEDEDED, 0xFF8F8F8F, 0xFF0B0B0B, "console.x.ai", "Paid credits: xAI has no free API tier."),
        new P("claude", "Claude", "https://api.anthropic.com/v1/messages", "claude-haiku-5-5", true, false,
              0xFF00E5FF, 0xFFB04CFF, 0xFF0A0E1A, "platform.claude.com/keys", "Paid credits."));

    public static P get(String id) {
        for (P p : ALL) if (p.id().equals(id)) return p;
        return ALL.get(0);
    }
    public static P next(String id) {
        for (int i = 0; i < ALL.size(); i++) if (ALL.get(i).id().equals(id)) return ALL.get((i + 1) % ALL.size());
        return ALL.get(0);
    }
}
