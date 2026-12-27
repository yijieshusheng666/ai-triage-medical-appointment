"use strict";

const portal = (() => {
    const staff = location.pathname === "/staff.html" || new URLSearchParams(location.search).has("staff");
    const loginPage = staff ? "/login.html?staff" : "/login.html";
    const roles = {PATIENT: "患者", DOCTOR: "医师", NURSE: "分诊台", MANAGER: "门诊管理", ADMIN: "系统管理员"};
    let current;
    const login = document.querySelector("#loginForm");

    async function request(path, options = {}) {
        const headers = {"X-Requested-With": "triage", ...options.headers};
        if (current) headers["X-Account"] = current.role + ":" + current.userId;
        const init = {method: options.method || "GET", headers};
        if (options.body !== undefined) {
            headers["Content-Type"] = "application/json";
            init.body = JSON.stringify(options.body);
        }
        let response;
        try {
            response = await fetch(path, init);
        } catch {
            throw new Error("网络连接失败，请检查网络后重试");
        }
        if (response.status === 401 && !login) {
            document.body.hidden = true;
            location.replace(loginPage);
        }
        const payload = await response.json().catch(() => null);
        if (!response.ok || payload?.code !== 0) {
            const error = new Error(payload?.message || "服务暂不可用，请稍后重试");
            error.status = response.status;
            throw error;
        }
        return payload.data;
    }

    if (login) {
        const account = login.elements.username;
        const code = login.elements.password;
        const error = document.querySelector("#loginError");
        if (staff) {
            document.querySelector("#loginTitle").textContent = "院内登录";
            document.querySelector("#loginIntro").textContent = "登录后按岗位权限进入门诊工作台";
            document.querySelector("#accountHint").textContent = "医师 DOCTOR.1、分诊台 NURSE.201、门诊管理 MANAGER.301、系统管理 ADMIN.401";
            account.value = "DOCTOR.1";
            const link = document.querySelector("#switchPortal");
            link.href = "/login.html";
            link.textContent = "切换到患者端";
        }
        code.addEventListener("input", () => {
            const line = code.value.trim().match(/^([A-Za-z]+\.\d+)=(.+)$/);
            if (line) {
                account.value = line[1];
                code.value = line[2];
            }
        });
        login.addEventListener("submit", async event => {
            event.preventDefault();
            const button = login.querySelector("button");
            button.disabled = true;
            error.hidden = true;
            try {
                const [role, id] = account.value.trim().toUpperCase().split(".");
                if (!Object.hasOwn(roles, role) || !/^\d+$/.test(id) || account.value.trim().split(".").length !== 2) {
                    throw new Error("请按提示填写完整账号");
                }
                await request("/api/session", {method: "POST", body: {role, userId: Number(id), code: code.value.trim()}});
                location.replace(role === "PATIENT" ? "/" : "/staff.html");
            } catch (e) {
                error.textContent = e.message;
                error.hidden = false;
                code.select();
            } finally {
                button.disabled = false;
            }
        });
    }

    function withRetry(selector, load) {
        let latest = 0;
        return async function retry() {
            const requestId = ++latest;
            try {
                await load();
            } catch (error) {
                if (requestId === latest && error.status !== 401) {
                    showLoadError(document.querySelector(selector), error.message, retry);
                }
            }
        };
    }

    function showLoadError(container, message, retry) {
        const note = document.createElement("div");
        note.className = "note note-warn";
        note.setAttribute("role", "alert");
        const button = document.createElement("button");
        button.className = "btn btn-ghost btn-sm";
        button.type = "button";
        button.textContent = "重试";
        button.addEventListener("click", retry, {once: true});
        note.append(message, button);
        container.replaceChildren(note);
    }

    async function start(init) {
        try {
            current = await request("/api/session");
            if (staff === (current.role === "PATIENT")) {
                location.replace(loginPage);
                return;
            }
            document.querySelector("#logout").addEventListener("click", async () => {
                try {
                    await request("/api/session", {method: "DELETE"});
                    location.replace(loginPage);
                } catch (e) {
                    window.alert(e.message);
                }
            });
            document.body.hidden = false;
            await init(current, roles[current.role]);
        } catch (e) {
            if (e.status !== 401) {
                document.body.hidden = false;
                document.body.textContent = "暂时无法加载，请刷新重试。";
            }
        }
    }
    window.addEventListener("pageshow", event => {
        if (event.persisted) location.reload();
    });
    function date(offset) {
        return new Intl.DateTimeFormat("sv-SE", {timeZone: "Asia/Shanghai"})
            .format(new Date(Date.now() + offset * 86400000));
    }
    return {request, start, date, withRetry};
})();
