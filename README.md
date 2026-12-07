# MineAI

A premium in-game AI chat assistant for **Paper 1.21.11 / Java 21**.

## Current implementation
- `/ai` opens a 54-slot black inventory GUI with white text and shiny-gold accents.
- Chat with AI using the Minecraft chat input prompt.
- Player-specific conversation history saved under `plugins/MineAI/conversations`.
- New Conversation, Recent History and Knowledge Center entry points.
- Async HTTP requests, per-player cooldown, configurable message size/history and request timeout.
- No API key field and no Authorization header are sent.

## Provider link compatibility — important
A normal consumer chat webpage URL is not automatically an AI API. MineAI does not scrape websites, reuse browser cookies, call undocumented private endpoints, or bypass authentication. The configured URL must be a full, authorized **OpenAI-compatible Chat Completions endpoint** that explicitly accepts unauthenticated requests. Therefore, keyless operation is possible only with a provider that offers keyless access. The selected provider may require a specific model name in `config.yml`; the default is `default`.

## Setup
1. Build with Java 21 and Maven: `mvn clean package`.
2. Put `target/MineAI.jar` into the server `plugins` folder and restart.
3. Admin runs `/mineai setlink <full-chat-completions-endpoint>`.
4. Players run `/ai`.

Commands:
- `/ai` — open the player assistant.
- `/mineai setlink <url>` — save a compatible endpoint.
- `/mineai status` — show whether an endpoint is configured (not a live test).
- `/mineai reload` — reload configuration.

Permissions:
- `mineai.use` — default true.
- `mineai.admin` — default op.

## Configuration
See `src/main/resources/config.yml` for provider model, timeout, message limits, cooldown and history settings.

## Privacy
Conversation history is stored locally per player UUID. Prompts and retained conversation context are sent to the configured provider. Server owners should tell players which provider is connected and manage stored data appropriately. Answers depend on the connected provider; web browsing and up-to-date factual retrieval are not guaranteed.

## Build
GitHub Actions builds the shaded JAR and uploads `MineAI.jar` as a workflow artifact.