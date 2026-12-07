# MineAI Backend

Private Node.js API bridge used by the Paper plugin. The OpenAI API key stays on this backend and is never shipped inside the plugin JAR.

## Required environment variables

- `OPENAI_API_KEY`: private API key from the AI provider.
- `MINEAI_BACKEND_TOKEN`: long random shared secret; must match the plugin config.
- `OPENAI_MODEL`: model name (defaults to `gpt-4.1-mini`).
- `PORT`: port supplied by the hosting provider (defaults to `8080`).

## Run

Use Node.js 20 or newer:

```sh
npm start
```

Health check: `GET /health`

Chat endpoint: `POST /v1/chat` with an Authorization bearer token and JSON body:

```json
{
  "playerId": "player-uuid",
  "messages": [
    { "role": "user", "content": "Hello MineAI" }
  ]
}
```

The endpoint validates the shared token and message payload, limits request size, and forwards requests to the OpenAI API. Do not commit real keys or tokens to Git.
