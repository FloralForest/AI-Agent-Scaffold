(() => {
    "use strict";
    const app = window.Workbench;
    if (app.readLogin()) { location.replace("./index.html"); return; }
    app.clearLogin();
    const form = document.getElementById("loginForm");
    const username = document.getElementById("username");
    const password = document.getElementById("password");
    const error = document.getElementById("loginError");
    const submit = document.getElementById("loginButton");
    document.getElementById("fillDemo").addEventListener("click", () => { username.value = "admin"; password.value = "admin"; error.textContent = ""; username.focus(); });
    document.getElementById("togglePassword").addEventListener("click", event => {
        const show = password.type === "password";
        password.type = show ? "text" : "password";
        const button = event.currentTarget;
        button.setAttribute("aria-label", show ? "隐藏密码" : "显示密码");
        button.title = button.getAttribute("aria-label");
        button.replaceChildren();
        const icon = document.createElement("i");
        icon.dataset.lucide = show ? "eye-off" : "eye";
        button.append(icon); app.icons();
    });
    form.addEventListener("submit", event => {
        event.preventDefault();
        error.textContent = "";
        username.removeAttribute("aria-invalid"); password.removeAttribute("aria-invalid");
        if (!username.value.trim() || !password.value) {
            error.textContent = "请输入账号和密码。";
            const invalid = !username.value.trim() ? username : password;
            invalid.setAttribute("aria-invalid", "true"); invalid.focus(); return;
        }
        if (username.value.trim() !== "admin" || password.value !== "admin") {
            error.textContent = "账号或密码错误，请重新输入。";
            password.setAttribute("aria-invalid", "true"); password.focus(); return;
        }
        submit.disabled = true;
        app.writeLogin(username.value.trim());
        if (!app.readLogin()) { error.textContent = "浏览器未能保存登录标记，请允许本站 Cookie 后重试。"; submit.disabled = false; return; }
        location.replace("./index.html");
    });
})();
