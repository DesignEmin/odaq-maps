import { createDefaultState, handleOdaqRequest } from "./src/core.mjs";

/**
 * Cloudflare Workers Entrypoint ($0/month free tier: 100,000 req/day + KV storage + automatic HTTPS).
 * Bind a Workers KV namespace named `ODAQ_KV` in wrangler.toml, and set secrets via `wrangler secret put`:
 *   - MASTER_ENCRYPTION_KEY
 *   - SESSION_SECRET
 *   - ADMIN_USERNAME
 *   - ADMIN_INITIAL_PASSWORD
 *   - ADMIN_TOTP_SECRET
 */
export default {
  async fetch(request, env) {
    const storage = {
      async load() {
        if (env.ODAQ_KV) {
          const raw = await env.ODAQ_KV.get("odaq_state_v1", "json");
          if (raw) return raw;
        }
        return createDefaultState();
      },
      async save(state) {
        if (env.ODAQ_KV) {
          await env.ODAQ_KV.put("odaq_state_v1", JSON.stringify(state));
        }
      }
    };
    return handleOdaqRequest(request, env, storage);
  }
};
