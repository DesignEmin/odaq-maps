import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import { createDefaultState, handleOdaqRequest } from "./src/core.mjs";

const PORT = Number(process.env.PORT || 8787);
const DATA_DIR = process.env.ODAQ_DATA_DIR || path.resolve(process.cwd(), "data");
const STATE_FILE = path.join(DATA_DIR, "state.json");

fs.mkdirSync(DATA_DIR, { recursive: true });

let cachedState = null;
const storage = {
  async load() {
    if (cachedState) return cachedState;
    if (fs.existsSync(STATE_FILE)) {
      cachedState = JSON.parse(fs.readFileSync(STATE_FILE, "utf-8"));
    } else {
      cachedState = createDefaultState();
    }
    return cachedState;
  },
  async save(state) {
    cachedState = state;
    fs.writeFileSync(STATE_FILE, JSON.stringify(state, null, 2), { mode: 0o600 });
  }
};

const server = http.createServer(async (req, res) => {
  try {
    const chunks = [];
    for await (const chunk of req) chunks.push(chunk);
    const body = chunks.length > 0 ? Buffer.concat(chunks) : undefined;
    const fullUrl = `http://${req.headers.host || "localhost:" + PORT}${req.url || "/"}`;

    const webReq = new Request(fullUrl, {
      method: req.method,
      headers: req.headers,
      body: req.method === "GET" || req.method === "HEAD" ? undefined : body
    });

    const webRes = await handleOdaqRequest(webReq, process.env, storage);
    const outHeaders = {};
    webRes.headers.forEach((v, k) => { outHeaders[k] = v; });
    res.writeHead(webRes.status, outHeaders);
    const arrBuf = await webRes.arrayBuffer();
    res.end(Buffer.from(arrBuf));
  } catch (err) {
    res.writeHead(500, { "Content-Type": "application/json" });
    res.end(JSON.stringify({ error: "SERVER_ERROR", detail: String(err.message || err) }));
  }
});

server.listen(PORT, "0.0.0.0", () => {
  console.log(`ODAQ MAPS Secure Proxy & Admin API listening on http://0.0.0.0:${PORT}`);
});
