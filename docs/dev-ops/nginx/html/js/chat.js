(() => {
    "use strict";
    const app = window.Workbench;
    const login = app.requireLogin();
    if (!login) return;
    const byId = id => document.getElementById(id);
    const dom = {select: byId("agentSelect"), description: byId("agentDescription"), reload: byId("reloadAgents"), newChat: byId("newChatButton"), list: byId("messageList"), empty: byId("emptyState"), form: byId("chatForm"), input: byId("messageInput"), send: byId("sendButton"), error: byId("pageError"), request: byId("requestState"), state: byId("conversationState"), title: byId("agentTitle"), service: byId("serviceState"), label: byId("conversationLabel")};
    let agents = [], sessionId = "", busy = false, generation = 0, pending = null, loadingAgents = false, turns = 0;
    byId("userName").textContent = login.user;
    const storageKey = "ai_agent:last_agent:" + login.user;
    const remember = value => { try { localStorage.setItem(storageKey, value); } catch (_) {} };
    const remembered = () => { try { return localStorage.getItem(storageKey) || ""; } catch (_) { return ""; } };
    function selected() { return agents.find(x => x.agentId === dom.select.value); }
    function state(text) { dom.state.textContent = text; }
    function controls() {
        const available = Boolean(selected()) && !loadingAgents;
        dom.input.disabled = !available || busy;
        dom.send.disabled = !available || busy;
        dom.newChat.disabled = !available || busy;
        dom.select.disabled = busy || loadingAgents;
        dom.reload.disabled = busy || loadingAgents;
        dom.request.textContent = busy ? "智能体正在思考…" : available ? "准备就绪" : "请先连接并选择智能体";
        dom.send.querySelector("span").textContent = busy ? "等待中" : "发送";
    }
    function service(text, kind) {
        dom.service.className = "service-state " + kind;
        dom.service.querySelector("span:last-child").textContent = text;
    }
    function reset() {
        generation++; sessionId = ""; turns = 0;
        dom.list.replaceChildren(dom.empty); dom.empty.hidden = false;
        dom.error.textContent = ""; dom.label.textContent = "尚未开始对话";
        state("新对话"); controls();
    }
    function agentChanged() {
        reset();
        const agent = selected();
        dom.title.textContent = agent?.agentName || "选择智能体";
        dom.description.textContent = agent?.agentDesc || "请选择一个可用智能体";
        if (agent) remember(agent.agentId);
    }
    function nearBottom() { return dom.list.scrollHeight - dom.list.scrollTop - dom.list.clientHeight < 100; }
    function scroll(force = false) { if (force || nearBottom()) dom.list.scrollTop = dom.list.scrollHeight; }
    function bubble(role, text, waiting = false) {
        dom.empty.hidden = true;
        const row = document.createElement("article");
        row.className = "message-row " + role + (waiting ? " waiting" : "");
        const meta = document.createElement("div"); meta.className = "message-meta";
        const icon = document.createElement("i"); icon.dataset.lucide = waiting ? "loader-circle" : role === "user" ? "user-round" : "sparkles";
        const author = document.createElement("span"); author.textContent = role === "user" ? "你" : selected()?.agentName || "智能体";
        meta.append(icon, author);
        const body = document.createElement("div"); body.className = "bubble";
        const content = document.createElement("div"); content.className = "bubble-content"; content.textContent = text;
        body.append(content); row.append(meta, body); dom.list.append(row); app.icons();
        return {row, body, content, icon};
    }
    function result(target, text, failed = false) {
        target.row.classList.remove("waiting", "failed");
        if (failed) target.row.classList.add("failed");
        target.content.textContent = text;
        target.body.querySelector(".retry-button")?.remove();
        const oldIcon = target.row.querySelector(".message-meta svg, .message-meta i");
        const icon = document.createElement("i"); icon.dataset.lucide = failed ? "circle-alert" : "sparkles"; oldIcon?.replaceWith(icon); app.icons();
    }
    async function send(message, existing = null) {
        if (busy || !message.trim() || !selected()) return;
        if (!app.requireLogin()) return;
        const agentId = dom.select.value, token = generation;
        busy = true; pending = new AbortController(); controls(); dom.error.textContent = "";
        if (!existing) { bubble("user", message); dom.input.value = ""; dom.input.style.height = ""; }
        const target = existing || bubble("agent", "正在等待回答…", true);
        if (existing) { target.row.classList.remove("failed"); target.row.classList.add("waiting"); target.content.textContent = "正在重新等待回答…"; target.body.querySelector(".retry-button")?.remove(); }
        state("正在处理"); scroll(true);
        try {
            // 会话只在首次发送时创建，同一对话后续复用；新建或切换智能体会清空该编号。
            if (!sessionId) {
                const created = await app.request("/api/v1/create_session", {method: "POST", body: {agentId, userId: login.user}, signal: pending.signal});
                if (!created || typeof created.sessionId !== "string" || !created.sessionId) throw new app.ApiError("创建会话失败：服务未返回会话编号。", "protocol");
                sessionId = created.sessionId;
            }
            const data = await app.request("/api/v1/chat", {method: "POST", body: {agentId, userId: login.user, sessionId, message}, signal: pending.signal});
            // 退出、切换或重建后，迟到的响应不得进入另一轮对话。
            if (token !== generation) return;
            if (!data || typeof data.content !== "string" || !data.content.trim()) throw new app.ApiError("智能体没有返回可显示的内容。", "protocol");
            result(target, data.content); turns++;
            dom.label.textContent = "当前对话 · " + turns + " 轮";
            state("已回复");
        } catch (error) {
            if (token !== generation || error.kind === "cancelled") return;
            result(target, error.message || "请求失败，请稍后重试。", true);
            if (error.code === "0002") sessionId = "";
            state("本次请求未完成");
            const retry = document.createElement("button"); retry.type = "button"; retry.className = "button retry-button";
            retry.textContent = "重试"; retry.title = "手动重发此问题，可能重复执行";
            retry.addEventListener("click", () => { if (token === generation && agentId === dom.select.value) send(message, target); });
            target.body.append(retry);
            dom.error.textContent = error.kind === "timeout" ? "超时不代表服务端已取消；重试可能重复执行。" : "";
        } finally {
            if (token === generation) { busy = false; pending = null; controls(); scroll(); dom.input.focus(); }
        }
    }
    async function loadAgents() {
        if (busy || loadingAgents) return;
        loadingAgents = true; controls(); dom.error.textContent = ""; service("连接中", "");
        try {
            const data = await app.request("/api/v1/query_ai_agent_config_list", {timeoutMs: 15000});
            if (!Array.isArray(data)) throw new app.ApiError("智能体列表格式不正确。", "protocol");
            const previous = dom.select.value || remembered();
            agents = data.filter(x => x && x.agentId != null && typeof x.agentName === "string").map(x => ({agentId: String(x.agentId), agentName: x.agentName, agentDesc: String(x.agentDesc || "")}));
            dom.select.replaceChildren();
            if (!agents.length) { const empty = document.createElement("option"); empty.value = ""; empty.textContent = "暂无可用智能体"; dom.select.append(empty); state("暂无可用智能体"); dom.title.textContent = "暂无智能体"; dom.description.textContent = "请检查服务端智能体配置"; }
            else {
                agents.forEach(agent => { const option = document.createElement("option"); option.value = agent.agentId; option.textContent = agent.agentName; dom.select.append(option); });
                dom.select.value = agents.some(x => x.agentId === previous) ? previous : agents[0].agentId;
                if (!sessionId || dom.select.value !== previous) agentChanged();
            }
            service("服务可用", "connected");
        } catch (error) {
            agents = []; dom.select.replaceChildren();
            const option = document.createElement("option"); option.value = ""; option.textContent = "连接失败"; dom.select.append(option);
            dom.error.textContent = error.message || "连接失败，请重试。"; dom.title.textContent = "服务暂不可用"; dom.description.textContent = "启动服务后，刷新智能体列表。"; state("等待重新连接"); service("未连接", "failed");
        } finally { loadingAgents = false; controls(); }
    }
    dom.select.addEventListener("change", agentChanged);
    dom.newChat.addEventListener("click", () => { reset(); dom.input.focus(); });
    dom.reload.addEventListener("click", loadAgents);
    dom.form.addEventListener("submit", event => { event.preventDefault(); send(dom.input.value.trim()); });
    dom.input.addEventListener("keydown", event => { if (event.key === "Enter" && !event.shiftKey && !event.isComposing && event.keyCode !== 229) { event.preventDefault(); dom.form.requestSubmit(); } });
    dom.input.addEventListener("input", () => { dom.input.style.height = "auto"; dom.input.style.height = Math.min(dom.input.scrollHeight, 180) + "px"; });
    byId("logoutButton").addEventListener("click", () => { generation++; pending?.abort(); app.clearLogin(); location.replace("./login.html"); });
    window.addEventListener("pageshow", () => { if (!app.readLogin()) location.replace("./login.html"); });
    loadAgents();
})();
