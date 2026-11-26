(() => {
    "use strict";
    const COOKIE = "ai_agent_login";
    const MAX_AGE = 7 * 86400;
    class ApiError extends Error {
        constructor(message, kind, code = "") { super(message); this.kind = kind; this.code = code; }
    }
    function icons() { window.lucide?.createIcons({attrs: {"stroke-width": 1.8}}); }
    function readLogin() {
        try {
            const item = document.cookie.split(";").map(x => x.trim()).find(x => x.startsWith(COOKIE + "="));
            if (!item) return null;
            const data = JSON.parse(decodeURIComponent(item.slice(COOKIE.length + 1)));
            const age = Date.now() - data.ts;
            if (typeof data.user !== "string" || !data.user.trim() || !Number.isFinite(data.ts) || age < -300000 || age > MAX_AGE * 1000) return null;
            return {user: data.user, ts: data.ts};
        } catch (_) { return null; }
    }
    function writeLogin(user) {
        const value = encodeURIComponent(JSON.stringify({user, ts: Date.now()}));
        document.cookie = COOKIE + "=" + value + "; Max-Age=" + MAX_AGE + "; Path=/; SameSite=Lax" + (location.protocol === "https:" ? "; Secure" : "");
    }
    function clearLogin() { document.cookie = COOKIE + "=; Max-Age=0; Path=/; SameSite=Lax"; }
    function requireLogin() {
        const data = readLogin();
        if (!data) { clearLogin(); location.replace("./login.html"); }
        return data;
    }
    async function request(path, {method = "GET", body, signal, timeoutMs} = {}) {
        const config = window.APP_CONFIG || {};
        const base = typeof config.API_BASE === "string" ? config.API_BASE.replace(/\/+$/, "") : "";
        const controller = new AbortController();
        let timedOut = false;
        const relay = () => controller.abort();
        if (signal?.aborted) controller.abort();
        signal?.addEventListener("abort", relay, {once: true});
        const timeout = setTimeout(() => { timedOut = true; controller.abort(); }, timeoutMs || config.REQUEST_TIMEOUT_MS || 180000);
        try {
            const response = await fetch(base + path, {method, signal: controller.signal, credentials: "same-origin", headers: body === undefined ? {Accept: "application/json"} : {Accept: "application/json", "Content-Type": "application/json"}, body: body === undefined ? undefined : JSON.stringify(body)});
            let payload;
            try { payload = await response.json(); } catch (error) {
                if (controller.signal.aborted) throw error;
                throw new ApiError("服务返回了无法识别的内容（HTTP " + response.status + "）", "protocol");
            }
            if (!response.ok) throw new ApiError("请求失败（HTTP " + response.status + "）", "http");
            // 必须同时满足 HTTP 和业务成功，缺少 code 也不能视为成功。
            if (!payload || payload.code !== "0000") throw new ApiError(String(payload?.info || "服务处理失败").slice(0, 240), "business", payload?.code || "");
            return payload.data;
        } catch (error) {
            if (error instanceof ApiError) throw error;
            if (controller.signal.aborted) throw new ApiError(timedOut ? "等待回答超时，请稍后手动重试。请求可能已在服务端执行。" : "已停止等待本次请求。", timedOut ? "timeout" : "cancelled");
            throw new ApiError("无法连接服务，请检查服务状态和网络后重试。", "network");
        } finally {
            clearTimeout(timeout);
            signal?.removeEventListener("abort", relay);
        }
    }
    window.Workbench = {icons, readLogin, writeLogin, clearLogin, requireLogin, request, ApiError};
    icons();
})();
