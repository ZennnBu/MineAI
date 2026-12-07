"use strict";

const http = require("node:http");

const PORT = Number(process.env.PORT || 8080);
const API_KEY = process.env.OPENAI_API_KEY || "";
const BACKEND_TOKEN = process.env.MINEAI_BACKEND_TOKEN || "";
const MODEL = process.env.OPENAI_MODEL || "gpt-4.1-mini";
const MAX_BODY = 24 * 1024;
const MAX_MESSAGES = 24;
const MAX_MESSAGE_CHARS = 2000;

function send(res, status, data) {
  const body = JSON.stringify(data);
  res.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "content-length": Buffer.byteLength(body),
    "cache-control": "no-store"
  });
  res.end(body);
}

function readJson(req) {
  return new Promise((resolve, reject) => {
    let raw = "";
    req.on("data", chunk => {
      raw += chunk;
      if (Buffer.byteLength(raw) > MAX_BODY) {
        reject(new Error("Request too large"));
        req.destroy();
      }
    });
    req.on("end", () => {
      try { resolve(JSON.parse(raw || "{}")); }
      catch { reject(new Error("Invalid JSON")); }
    });
    req.on("error", reject);
  });
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url || "/", "http://localhost");

  if (req.method === "GET" && url.pathname === "/health") {
    return send(res, 200, {
      status: "ok",
      aiConfigured: Boolean(API_KEY),
      model: MODEL
    });
  }

  if (req.method !== "POST" || url.pathname !== "/v1/chat") {
    return send(res, 404, { error: "Not found" });
  }

  if (!BACKEND_TOKEN || req.headers.authorization !== `Bearer ${BACKEND_TOKEN}`) {
    return send(res, 401, { error: "Unauthorized backend client" });
  }
  if (!API_KEY) return send(res, 503, { error: "AI provider is not configured" });

  try {
    const body = await readJson(req);
    if (typeof body.playerId !== "string" || !/^[a-f0-9-]{16,64}$/i.test(body.playerId)) {
      return send(res, 400, { error: "Invalid playerId" });
    }
    if (!Array.isArray(body.messages) || body.messages.length < 1 || body.messages.length > MAX_MESSAGES) {
      return send(res, 400, { error: "Invalid conversation history" });
    }

    const messages = body.messages.map(item => {
      if (!item || !["user", "assistant"].includes(item.role) ||
          typeof item.content !== "string" || !item.content.trim() ||
          item.content.length > MAX_MESSAGE_CHARS) {
        throw new Error("Invalid message");
      }
      return { role: item.role, content: item.content };
    });

    const upstream = await fetch("https://api.openai.com/v1/chat/completions", {
      method: "POST",
      headers: {
        "authorization": `Bearer ${API_KEY}`,
        "content-type": "application/json"
      },
      body: JSON.stringify({
        model: MODEL,
        messages: [
          { role: "system", content: "You are MineAI, a helpful, clear and friendly Minecraft server assistant. Keep replies suitable for a general Minecraft community." },
          ...messages
        ],
        max_tokens: 500,
        temperature: 0.7
      }),
      signal: AbortSignal.timeout(45000)
    });

    const result = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      const message = result?.error?.message || "AI provider request failed";
      return send(res, upstream.status === 429 ? 429 : 502, { error: message.slice(0, 240) });
    }

    const reply = result?.choices?.[0]?.message?.content?.trim();
    if (!reply) return send(res, 502, { error: "AI returned an empty response" });
    return send(res, 200, { reply });
  } catch (error) {
    const status = error.message === "Request too large" ? 413 : 400;
    return send(res, status, { error: error.message || "Request failed" });
  }
});

server.listen(PORT, "0.0.0.0", () => {
  console.log(`MineAI backend listening on port ${PORT}`);
});

process.on("SIGTERM", () => server.close(() => process.exit(0)));
