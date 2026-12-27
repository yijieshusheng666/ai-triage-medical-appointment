(() => {
    "use strict";

    const $ = (selector, root = document) => root.querySelector(selector);
    const $$ = (selector, root = document) => Array.from(root.querySelectorAll(selector));

    const ICONS = {
        alert: '<path d="M12 4l9 16H3zM12 10v4M12 17.5v.5"/>',
        check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
        chevron: '<path d="M9 6l6 6-6 6"/>',
        clock: '<path d="M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 7v5l3.5 2"/>',
        location: '<path d="M12 21s7-6.2 7-11a7 7 0 1 0-14 0c0 4.8 7 11 7 11zM12 12.5a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5z"/>',
        phone: '<path d="M6 3h3l2 5-2.5 1.5a11 11 0 0 0 5 5L15 12l5 2v3a2 2 0 0 1-2 2A16 16 0 0 1 4 5a2 2 0 0 1 2-2z"/>',
        shield: '<path d="M12 3l8 3v6c0 5-3.4 8.2-8 9-4.6-.8-8-4-8-9V6z"/>',
        info: '<path d="M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 11v5M12 8v.5"/>',
        calendar: '<path d="M4 6h16v14H4zM4 10h16M8.5 3.5v4M15.5 3.5v4"/>',
        refresh: '<path d="M20 12a8 8 0 1 1-2.6-5.9M20 4v4h-4"/>',
        sparkles: '<path d="M12 3.5l1.9 4.8 4.8 1.9-4.8 1.9L12 17l-1.9-4.9-4.8-1.9 4.8-1.9z"/>',
        hospital: '<path d="M4 21V8.5L12 3l8 5.5V21M9.5 21v-5h5v5M12 8v4M10 10h4"/>',
        ticket: '<path d="M4 7h16v3a2 2 0 0 0 0 4v3H4v-3a2 2 0 0 0 0-4zM13 7v10"/>',
        doc: '<path d="M7 3h7l5 5v13H7zM14 3v5h5M10 13h7M10 17h5"/>',
    };

    const icon = (name, cls = "") =>
        `<svg class="ic ${cls}" viewBox="0 0 24 24" aria-hidden="true">${ICONS[name] || ""}</svg>`;

    const state = {
        patientName: "患者",
        visitors: [],
        triageVisitorId: null,
        triagePhase: "idle",
        triageSessionId: null,
        pendingQuestions: [],
        answerRounds: 0,
        collected: [],
        emergencyOverride: false,
        triageDeptId: null,
        triageDeptName: "",
        deptTree: [],
        departmentsLoaded: false,
        selectedDeptId: null,
        selectedDeptName: "",
        selectedDoctorId: null,
        selectedSchedule: null,
        selectedDate: null,
        bookingKey: null,
        schedules: new Map(),
        appointments: [],
        appointmentFilter: "ALL",
        appointmentRequest: 0,
        rescheduleAppointment: null,
        followUpAppointment: null,
        reportVisitorId: null,
        selectedReportId: null,
    };

    const STATUS_LABEL = {BOOKED: "已预约", CHECKED_IN: "已签到", CANCELLED: "已取消", MISSED: "爽约"};
    const STATUS_TAG = {BOOKED: "tag-brand", CHECKED_IN: "tag-ok", CANCELLED: "tag-neutral", MISSED: "tag-warn"};
    const PERIOD_LABEL = {AM: "上午", PM: "下午"};
    const URGENCY_TAG = {EMERGENCY: "tag-danger", URGENT: "tag-warn", NORMAL: "tag-ok"};
    const RELATION_LABEL = {SELF: "本人", SPOUSE: "配偶", CHILD: "子女", PARENT: "父母", OTHER: "其他家属"};

    const FIELD_LABEL = {
        symptom: "症状",
        location: "部位",
        duration: "时长",
        nature: "性质",
        trigger: "诱因",
        accompanying: "伴随症状",
        history: "既往史",
    };

    const FIELD_OPTIONS = {
        symptom: ["胸口闷", "上腹隐痛", "右侧头痛", "腰部酸痛"],
        location: ["胸口", "上腹", "头部", "腰部"],
        duration: ["2 小时内", "今天刚出现", "2-3 天", "一周以上"],
        nature: ["胀痛", "刺痛", "烧灼感", "闷痛"],
        trigger: ["活动后加重", "进食后加重", "躺下时加重", "休息后缓解"],
        accompanying: ["没有", "出冷汗", "恶心", "发热", "气短"],
        history: ["没有", "高血压", "糖尿病", "心脏病"],
    };

    const MAX_ROUNDS = 5;

    /* ---------------- 基础工具 ---------------- */

    function esc(value) {
        if (value === null || value === undefined) return "";
        return String(value)
            .replaceAll("&", "&amp;")
            .replaceAll("<", "&lt;")
            .replaceAll(">", "&gt;")
            .replaceAll('"', "&quot;")
            .replaceAll("'", "&#39;");
    }

    let toastTimer = null;

    function toast(message, isError = false) {
        const el = $("#toast");
        const modal = document.querySelector("dialog[open]");
        (modal || document.body).appendChild(el);
        if (modal) modal.addEventListener("close", () => document.body.appendChild(el), {once: true});
        el.textContent = message;
        el.classList.toggle("error", isError);
        el.classList.add("show");
        clearTimeout(toastTimer);
        toastTimer = setTimeout(() => el.classList.remove("show"), 3600);
    }

    const api = portal.request;

    function handleError(error) {
        console.error(error);
        toast(error.message || "操作失败，请稍后重试", true);
    }

    function formatDateTime(value) {
        if (!value) return "";
        return String(value).replace("T", " ").slice(0, 16);
    }

    function todayString(offset = 0) {
        return portal.date(offset);
    }

    function weekdayLabel(dateStr) {
        const today = todayString();
        if (dateStr === today) return "今天";
        if (dateStr === todayString(1)) return "明天";
        const date = new Date(`${dateStr}T00:00:00`);
        if (Number.isNaN(date.getTime())) return "";
        return ["周日", "周一", "周二", "周三", "周四", "周五", "周六"][date.getDay()];
    }

    function shortDate(dateStr) {
        return String(dateStr).slice(5).replace("-", "/");
    }

    function randomKey() {
        if (window.crypto && crypto.randomUUID) return crypto.randomUUID();
        return `key-${Date.now()}-${Math.random().toString(16).slice(2)}`;
    }

    function skeleton(count = 3) {
        return Array.from({length: count}, () => `<div class="skeleton skeleton-card"></div>`).join("");
    }

    function emptyState(text, actionHtml = "") {
        return `<div class="empty">
            <span class="empty-badge">${icon("info", "ic-lg")}</span>
            <span>${esc(text)}</span>
            ${actionHtml}
        </div>`;
    }

    function statusTag(status) {
        return `<span class="tag ${STATUS_TAG[status] || "tag-neutral"}">${esc(STATUS_LABEL[status] || status)}</span>`;
    }

    function urgencyTag(urgency, label) {
        return `<span class="tag ${URGENCY_TAG[urgency] || "tag-neutral"}">${esc(label || urgency)}</span>`;
    }

    function fillSelect(select, items, valueKey, label, selectedValue) {
        if (!select) return;
        select.innerHTML = items.map((item) => {
            const value = item[valueKey];
            return `<option value="${esc(value)}" ${String(value) === String(selectedValue) ? "selected" : ""}>${esc(label(item))}</option>`;
        }).join("");
    }

    /* ---------------- 就诊人 ---------------- */

    async function loadVisitors() {
        state.visitors = await api("/api/visitors");
        const options = state.visitors.map((visitor) => ({
            id: visitor.id,
            label: `${visitor.name}（${RELATION_LABEL[visitor.relation] || "家属"}）`,
        }));
        const first = state.visitors[0] ? state.visitors[0].id : null;
        state.triageVisitorId = state.triageVisitorId || first;
        state.reportVisitorId = first;
        fillSelect($("#triageVisitor"), options, "id", (item) => item.label, state.triageVisitorId);
        fillSelect($("#reportVisitor"), options, "id", (item) => item.label, first);
        fillSelect($("#bookVisitor"), options, "id", (item) => item.label, first);
        const self = $("#visitorRelation option[value=SELF]");
        self.disabled = state.visitors.some(visitor => visitor.relation === "SELF");
        if (self.disabled && self.selected) $("#visitorRelation").value = "OTHER";
        renderVisitors();
    }

    function renderVisitors() {
        const container = $("#visitorList");
        if (!container) return;
        if (!state.visitors.length) {
            container.innerHTML = emptyState("尚未绑定就诊人");
            return;
        }
        container.innerHTML = state.visitors.map((visitor) => `
            <div class="item visitor">
                <span class="avatar">${esc(String(visitor.name || "").slice(0, 1))}</span>
                <div class="visitor__body">
                    <div class="visitor__name">${esc(visitor.name)}
                        <span class="tag tag-neutral">${esc(RELATION_LABEL[visitor.relation] || "家属")}</span>
                        ${visitor.verified ? '<span class="tag tag-ok">已实名</span>' : ""}
                    </div>
                    <div class="visitor__meta">证件号 ${esc(visitor.idCardMasked)} · 手机 ${esc(visitor.phoneMasked)}</div>
                </div>
            </div>
        `).join("");
    }

    async function loadVisitorList() {
        state.visitors = await api("/api/visitors");
        renderVisitors();
    }

    async function bindVisitor() {
        const name = $("#visitorName").value.trim();
        const idCard = $("#visitorIdCard").value.trim();
        const phone = $("#visitorPhone").value.trim();
        const relation = $("#visitorRelation").value;
        if (!name || !idCard || !phone) {
            toast("请填写姓名、证件号和手机号", true);
            return;
        }
        const button = $("#bindVisitor");
        button.disabled = true;
        try {
            await api("/api/visitors", {method: "POST", body: {name, idCard, phone, relation}});
            toast("绑定成功，实名信息已加密保存");
            $("#visitorName").value = "";
            $("#visitorIdCard").value = "";
            $("#visitorPhone").value = "";
            await loadVisitors();
            renderHome();
        } catch (error) {
            handleError(error);
        } finally {
            button.disabled = false;
        }
    }

    /* ---------------- 导航 ---------------- */

    function switchTab(name) {
        $$("nav.tabbar button").forEach((button) => {
            if (button.dataset.tab === name) {
                button.setAttribute("aria-current", "page");
            } else {
                button.removeAttribute("aria-current");
            }
        });
        $$(".panel").forEach((panel) => {
            panel.hidden = panel.id !== `panel-${name}`;
        });
        window.scrollTo(0, 0);
        if (name === "home") loadAppointments().catch(handleError);
        if (name === "mine") {
            const active = $(".segmented button[aria-selected='true']");
            switchSub(active ? active.dataset.sub : "appointments");
        }
        if (name === "booking" && !state.departmentsLoaded) {
            loadDepartments().catch(handleError);
        }
    }

    function switchSub(name) {
        $$(".segmented button").forEach((button) => {
            button.setAttribute("aria-selected", String(button.dataset.sub === name));
        });
        $$(".subpanel").forEach((panel) => {
            panel.hidden = panel.id !== `sub-${name}`;
        });
        if (name === "appointments") loadAppointments().catch(handleError);
        if (name === "reports") loadReports().catch(handleError);
        if (name === "visitors") loadVisitorList().catch(handleError);
    }

    function openMine(sub) {
        $$(".segmented button").forEach((button) => {
            button.setAttribute("aria-selected", String(button.dataset.sub === sub));
        });
        switchTab("mine");
    }

    /* ---------------- 首页 ---------------- */

    function renderHome() {
        const hour = new Date().getHours();
        const greet = hour < 6 ? "凌晨好" : hour < 11 ? "早上好" : hour < 14 ? "中午好" : hour < 18 ? "下午好" : "晚上好";
        $("#homeHello").textContent = `${greet}，${state.patientName}`;

        const alert = $("#homeAlert");
        const cancelled = state.appointments.filter(item => item.suspended && item.date >= todayString());
        alert.hidden = !cancelled.length;
        alert.innerHTML = cancelled.length
            ? `<span>有 ${cancelled.length} 条近期预约因停诊取消，不计爽约。</span>
               <button class="btn btn-ghost btn-sm" data-quick="appointments">查看预约</button>` : "";
        const container = $("#homeNext");
        const upcoming = state.appointments
            .filter(item => item.canCheckin || item.canChange || (item.queueNo && item.date === todayString()))
            .sort((a, b) => (a.date + a.period).localeCompare(b.date + b.period));
        const next = upcoming[0];
        if (!next) {
            container.innerHTML = emptyState("暂无待就诊的预约", `<button type="button" class="btn btn-soft btn-sm" data-go="booking">去挂号</button>`);
            return;
        }
        const canCheckin = next.canCheckin;
        container.innerHTML = `
            <div class="next-appt">
                <div class="next-appt__date">
                    <span>${esc(weekdayLabel(next.date))}</span>
                    <b>${esc(shortDate(next.date))}</b>
                    <span>${esc(next.periodLabel)}</span>
                </div>
                <div class="next-appt__body">
                    <div class="next-appt__title">${esc(next.deptName)} · ${esc(next.doctorName)}</div>
                    <div class="small muted truncate">${esc(next.visitorName)} · 序号 ${esc(next.seqNo)} · ${esc(next.location || "以院内指引为准")}</div>
                    <div class="row" style="margin-top:6px;">
                        ${statusTag(next.status)}
                        ${next.queueNo ? `<strong>候诊号 ${esc(next.queueNo)}</strong>` : ""}
                        ${canCheckin ? `<button type="button" class="btn btn-sm" data-action="checkin" data-id="${esc(next.id)}">签到</button>` : ""}
                        <button type="button" class="btn btn-ghost btn-sm" data-quick="appointments">查看详情</button>
                    </div>
                </div>
            </div>
        `;
    }

    /* ---------------- 智能问诊 ---------------- */

    function scrollChat() {
        const chat = $("#chat");
        chat.scrollTop = chat.scrollHeight;
    }

    function appendMessage(html, kind = "ai", asHtml = false) {
        const chat = $("#chat");
        const row = document.createElement("div");
        row.className = `msg msg--${kind}`;
        const bubble = document.createElement("div");
        bubble.className = "msg__bubble";
        if (asHtml) {
            bubble.innerHTML = html;
        } else {
            bubble.textContent = html;
        }
        if (kind === "ai") {
            const avatar = document.createElement("span");
            avatar.className = "avatar avatar-sm avatar-ai";
            avatar.setAttribute("aria-hidden", "true");
            avatar.innerHTML = icon("sparkles", "ic-sm");
            row.appendChild(avatar);
        }
        row.appendChild(bubble);
        chat.appendChild(row);
        scrollChat();
        return row;
    }

    function showTyping() {
        const chat = $("#chat");
        const row = document.createElement("div");
        row.className = "msg msg--ai";
        row.id = "typingRow";
        row.innerHTML = `<span class="avatar avatar-sm avatar-ai" aria-hidden="true">${icon("sparkles", "ic-sm")}</span>
            <div class="msg__bubble"><span class="typing" aria-label="正在分析"><i></i><i></i><i></i></span></div>`;
        chat.appendChild(row);
        scrollChat();
    }

    function hideTyping() {
        const row = $("#typingRow");
        if (row) row.remove();
    }

    function appendQuestions(questions) {
        if (!questions || !questions.length) return;
        const html = esc(questions[0].text);
        appendMessage(html, "ai", true);
    }

    function renderCollected() {
        const box = $("#collected");
        if (!state.collected.length) {
            box.hidden = true;
            box.innerHTML = "";
            return;
        }
        box.hidden = false;
        box.innerHTML = `<span class="collected__label">已采集</span>` + state.collected.map((item) =>
            `<span class="tag tag-brand">${esc(FIELD_LABEL[item.field] || item.field)}：${esc(item.answer)}</span>`
        ).join("");
    }

    function renderOptions() {
        const box = $("#options");
        const question = state.pendingQuestions[0];
        const options = question ? FIELD_OPTIONS[question.field] : null;
        if (!options || state.triagePhase !== "chatting") {
            box.hidden = true;
            box.innerHTML = "";
            return;
        }
        box.hidden = false;
        box.innerHTML = options.map((option) =>
            `<button type="button" class="option" data-option="${esc(option)}">${esc(option)}</button>`
        ).join("");
    }

    function setComposerMode(phase) {
        state.triagePhase = phase;
        $("#skipTriage").hidden = phase === "done";
        $("#answerInput").maxLength = phase === "idle" ? 1000 : 500;
        const composer = $("#composer");
        const input = $("#answerInput");
        const hint = $("#composerHint");
        const badge = $("#roundBadge");
        if (phase === "idle") {
            composer.hidden = false;
            input.placeholder = "用一句话描述主要不适，例如：这两天胸口闷，爬楼特别喘";
            input.value = "";
            hint.textContent = `按 Enter 发送，Shift + Enter 换行；最多追问 ${MAX_ROUNDS} 轮。`;
            badge.hidden = true;
        } else if (phase === "chatting") {
            composer.hidden = false;
            input.placeholder = "回答追问；没有的情况可以直接说“没有”";
            input.value = "";
            hint.textContent = `第 ${state.answerRounds + 1} 轮追问（最多 ${MAX_ROUNDS} 轮），可点上方选项快速回答。`;
            badge.hidden = false;
            badge.textContent = `第 ${state.answerRounds + 1}/${MAX_ROUNDS} 轮`;
        } else {
            composer.hidden = true;
            hint.textContent = "本次问诊已完成，可查看下方导诊建议或重新问诊。";
            badge.hidden = false;
            badge.textContent = "已完成";
        }
        renderOptions();
    }

    function resetTriage() {
        state.triageSessionId = null;
        state.pendingQuestions = [];
        state.answerRounds = 0;
        state.collected = [];
        state.emergencyOverride = false;
        state.emergencyRisk = false;
        $("#triageLinkNotice").hidden = true;
        $("#chat").innerHTML = "";
        $("#triageResultCard").hidden = true;
        $("#triageResult").innerHTML = "";
        renderCollected();
        setComposerMode("idle");
        appendMessage("你好，我是 AI 导诊助手。请用一句话描述主要不适，例如“这两天胸口闷，爬楼特别喘”，我会根据需要继续追问，最多 5 轮。", "ai");
    }

    async function startTriage(text) {
        const visitorId = Number($("#triageVisitor").value);
        if (!visitorId) {
            toast("请先选择就诊人", true);
            return;
        }
        appendMessage(text, "user");
        setComposerMode("chatting");
        showTyping();
        try {
            const data = await api("/api/triage/sessions", {
                method: "POST",
                body: {visitorId, chiefComplaint: text},
            });
            hideTyping();
            state.triageSessionId = data.sessionId;
            state.pendingQuestions = data.questions || [];
            state.collected.push({field: "symptom", answer: text.length > 14 ? `${text.slice(0, 14)}…` : text});
            renderCollected();
            if (data.notice) appendMessage(data.notice, "ai");
            if (data.result) {
                finishTriage(data.result);
            } else {
                appendQuestions(data.questions);
                setComposerMode("chatting");
            }
        } catch (error) {
            hideTyping();
            setComposerMode("idle");
            $("#answerInput").value = text;
            handleError(error);
        }
    }

    async function sendAnswer(text) {
        if (!state.triageSessionId) {
            toast("请先开始问诊", true);
            return;
        }
        const field = state.pendingQuestions[0] ? state.pendingQuestions[0].field : null;
        appendMessage(text, "user");
        setComposerMode("chatting");
        showTyping();
        try {
            const data = await api(`/api/triage/sessions/${state.triageSessionId}/answer`, {
                method: "POST",
                body: {field, answer: text},
            });
            hideTyping();
            if (field) {
                state.collected.push({field, answer: text.length > 12 ? `${text.slice(0, 12)}…` : text});
                renderCollected();
            }
            state.answerRounds += 1;
            state.pendingQuestions = data.questions || [];
            if (data.notice) appendMessage(data.notice, "ai");
            if (data.result) {
                finishTriage(data.result);
            } else {
                appendQuestions(data.questions);
                setComposerMode("chatting");
            }
        } catch (error) {
            hideTyping();
            setComposerMode("chatting");
            $("#answerInput").value = text;
            handleError(error);
        }
    }

    function submitComposer(text) {
        const value = (text !== undefined ? text : $("#answerInput").value).trim();
        if (!value) {
            toast(state.triagePhase === "idle" ? "请先描述主要不适" : "请输入回答", true);
            return;
        }
        if (state.sending || state.triagePhase === "done") return;
        if (value.length > $("#answerInput").maxLength) {
            toast("输入内容过长，请精简后再发送", true);
            return;
        }
        state.sending = true;
        const controls = [$("#sendAnswer"), $("#restartTriage"), $("#triageVisitor"), $("#answerInput")];
        controls.forEach(control => control.disabled = true);
        $("#skipTriage").disabled = true;
        const task = state.triagePhase === "idle" ? startTriage(value) : sendAnswer(value);
        task.catch(handleError).finally(() => {
            state.sending = false;
            $("#skipTriage").disabled = false;
            controls.forEach(control => control.disabled = false);
            if (state.triagePhase === "chatting") $("#answerInput").focus({preventScroll: true});
        });
    }

    function finishTriage(result) {
        state.triageSessionId = result.sessionId;
        state.emergencyRisk = !!result.emergency;
        if (!state.emergencyRisk) linkTriageToBooking(result);
        state.pendingQuestions = [];
        setComposerMode("done");
        appendMessage("已根据你的描述生成导诊建议，请查看下方结果。", "ai");
        renderTriageResult(result);
        const card = $("#triageResultCard");
        card.hidden = false;
        card.scrollIntoView({block: "nearest", behavior: "smooth"});
    }

    function renderTriageResult(result) {
        const box = $("#triageResult");
        state.triageDeptId = result.deptFirst.id;
        state.triageDeptName = result.deptFirst.name;
        const symptomNames = result.symptomNames && result.symptomNames.length
            ? result.symptomNames.join("、")
            : "暂未匹配到标准症状";
        const altHtml = (result.deptAlt || []).length
            ? `<div><dt>备选科室</dt><dd>${result.deptAlt.map((dept) => `<span class="tag tag-neutral">${esc(dept.name)}</span>`).join(" ")}</dd></div>`
            : "";
        const ruleHtml = (result.ruleHits || []).length
            ? `<div><dt>命中依据</dt><dd class="xs muted">${result.ruleHits.map((rule) => `${esc(rule.id)} ${esc(rule.name)}`).join("；")}</dd></div>`
            : "";

        let html = `
            <div class="result-banner urgency-${esc(result.urgency)}">
                <span class="result-banner__icon">${icon(result.urgency === "NORMAL" ? "check" : "alert")}</span>
                <div class="grow">
                    <div class="result-banner__label">建议就诊科室</div>
                    <div class="result-banner__dept">${esc(result.deptFirst.name)}</div>
                    <div class="result-banner__advice">${esc(result.urgencyAdvice || "")}</div>
                </div>
                ${urgencyTag(result.urgency, result.urgencyLabel)}
            </div>
            <dl class="kv">
                <div><dt>识别症状</dt><dd>${esc(symptomNames)}</dd></div>
                ${altHtml}
                <div><dt>推荐理由</dt><dd>${esc(result.reason || "")}</dd></div>
                ${ruleHtml}
            </dl>
        `;

        if (result.emergency) {
            html = `
                <div class="emergency-card" style="margin-top: var(--sp-4);">
                    <h3>急救指引</h3>
                    <p>系统识别到急诊指征，<strong>请立即前往急诊或拨打急救电话</strong>。</p>
                    <a class="call-btn" href="tel:${esc(result.emergency.callNumber)}">${icon("phone")}拨打 ${esc(result.emergency.callNumber)}</a>
                    <dl class="kv">
                        ${ruleHtml}
                        <div><dt>示例地址</dt><dd>${esc(result.emergency.address)}</dd></div>
                        <div><dt>示例路线</dt><dd>${esc(result.emergency.route)}</dd></div>
                    </dl>
                    <div>
                        <div class="label">来院途中注意事项</div>
                        <ul class="precaution-list">${(result.emergency.precautions || []).map((item) => `<li>${esc(item)}</li>`).join("")}</ul>
                    </div>
                    <p class="small">以上地址和路线仅供演示，请勿据此导航。</p>
                    <button type="button" class="btn btn-ghost" id="overrideEmergencyBooking">我仍要预约门诊</button>
                </div>
            `;
        } else {
            html += `
                <div class="divider"></div>
                <div class="card-head" style="margin-bottom: var(--sp-2);">
                    <h3 class="card-title" style="font-size: var(--fs-md);">该科室可预约医生</h3>
                    <button type="button" class="btn btn-ghost btn-sm" id="goBookingFromTriage">查看全部号源</button>
                </div>
                <div id="triageDoctorList" class="list">${skeleton(2)}</div>
            `;
        }

        html += `<p class="xs muted" style="margin-top: var(--sp-3);">${esc(result.disclaimer || "本建议仅供参考，请以医师诊断为准")}</p>`;
        box.innerHTML = html;

        const go = $("#goBookingFromTriage");
        if (go) {
            go.addEventListener("click", () => {
                linkTriageToBooking(result);
                jumpToBooking(result.deptFirst.id, result.deptFirst.name).catch(handleError);
            });
        }
        const override = $("#overrideEmergencyBooking");
        if (override) {
            override.addEventListener("click", () => $("#emergencyDialog").showModal());
        }
        if (!result.emergency) {
            loadTriageDoctors(result.deptFirst.id).catch(handleError);
        }
    }

    async function loadTriageDoctors(deptId) {
        const container = $("#triageDoctorList");
        if (!container) return;
        const [staff, schedules] = await Promise.all([
            api(`/api/doctors?deptId=${encodeURIComponent(deptId)}`),
            api(`/api/schedules?deptId=${encodeURIComponent(deptId)}`),
        ]);
        const available = new Set(schedules.items.filter(slotAvailable).map(item => item.doctorId));
        const doctors = staff.filter(doctor => available.has(doctor.id));
        if (!doctors.length) {
            container.innerHTML = emptyState("该科室暂无可预约医生");
            return;
        }
        container.innerHTML = doctors.slice(0, 3).map((doctor) => `
            <button type="button" class="doctor" data-triage-doctor="${esc(doctor.id)}">
                <span class="avatar">${esc(String(doctor.name || "").slice(0, 1))}</span>
                <span class="doctor__body">
                    <span class="doctor__name">${esc(doctor.name)}
                        <span class="tag tag-neutral">${esc(doctor.title || "医师")}</span>
                    </span>
                    <span class="doctor__exp">${esc(doctor.expertise || "")}</span>
                </span>
                <span class="btn btn-soft btn-sm">预约</span>
            </button>
        `).join("");
    }

    function linkTriageToBooking(result) {
        const notice = $("#triageLinkNotice");
        notice.hidden = false;
        notice.innerHTML = `${icon("shield")}<span>本次预约将关联导诊建议：<strong>${esc(result.deptFirst.name)}</strong>${result.urgencyLabel ? `（${esc(result.urgencyLabel)}）` : ""}。医师端可见导诊记录。</span>`;
    }

    /* ---------------- 挂号 ---------------- */

    async function loadDepartments() {
        state.deptTree = await api("/api/departments/tree");
        state.departmentsLoaded = true;
        renderDepartments($("#deptSearch").value);
    }

    function renderDepartments(keyword = "") {
        const container = $("#deptTree");
        const kw = keyword.trim().toLowerCase();
        const groups = [];
        const loose = [];
        state.deptTree.forEach((root) => {
            const children = root.children || [];
            if (children.length) {
                groups.push({name: root.name, items: children});
            } else {
                loose.push(root);
            }
        });
        if (loose.length) groups.push({name: "其他科室", items: loose});

        const html = groups.map((group) => {
            const items = group.items.filter((dept) => !kw || dept.name.toLowerCase().includes(kw));
            if (!items.length) return "";
            return `
                <div class="dept-group">
                    <div class="dept-group__title">${esc(group.name)}</div>
                    <div class="dept-grid">
                        ${items.map((dept) => `
                            <button type="button" class="dept-btn" data-dept-id="${esc(dept.id)}" data-dept-name="${esc(dept.name)}"
                                    aria-pressed="${String(dept.id) === String(state.selectedDeptId)}">
                                <span class="dept-btn__dot"></span>${esc(dept.name)}
                            </button>
                        `).join("")}
                    </div>
                </div>
            `;
        }).join("");

        container.innerHTML = html || emptyState("没有匹配的科室");
    }

    function setBookingStep(step) {
        const order = ["dept", "doctor", "slot"];
        const index = order.indexOf(step);
        $$("#bookingSteps li").forEach((li) => {
            const liIndex = order.indexOf(li.dataset.step);
            li.classList.toggle("done", liIndex < index);
            if (liIndex === index) {
                li.setAttribute("aria-current", "step");
            } else {
                li.removeAttribute("aria-current");
            }
        });
    }

    async function selectDept(deptId, deptName) {
        state.selectedDeptId = Number(deptId);
        state.selectedDeptName = deptName;
        $("#doctorCard").classList.remove("is-compact");
        $("#doctorPicked").hidden = true;
        state.selectedDoctorId = null;
        state.selectedDate = null;
        $$("#deptTree .dept-btn").forEach((button) => {
            button.setAttribute("aria-pressed", String(Number(button.dataset.deptId) === state.selectedDeptId));
        });
        $("#doctorCard").hidden = false;
        $("#doctorDeptName").textContent = deptName;
        $("#slotCard").hidden = true;
        $("#credentialCard").hidden = true;
        $("#deptCard").classList.add("is-compact");
        $("#deptPicked").hidden = false;
        $("#deptPickedName").textContent = deptName;
        setBookingStep("doctor");
        const container = $("#doctorList");
        container.innerHTML = skeleton(2);
        const [doctors, scheduleData] = await Promise.all([
            api(`/api/doctors?deptId=${encodeURIComponent(deptId)}`),
            api(`/api/schedules?deptId=${encodeURIComponent(deptId)}`).catch(() => ({items: []})),
        ]);
        if (state.selectedDeptId !== Number(deptId)) return;
        const availability = new Map();
        (scheduleData.items || []).forEach((item) => {
            if (!slotAvailable(item)) return;
            const current = availability.get(item.doctorId);
            if (!current || String(item.date) < String(current.date)) {
                availability.set(item.doctorId, item);
            }
        });
        if (!doctors.length) {
            container.innerHTML = emptyState("该科室暂无可预约医生");
            return;
        }
        container.innerHTML = doctors.map((doctor) => {
            const next = availability.get(doctor.id);
            return `
                <button type="button" class="doctor" data-doctor-id="${esc(doctor.id)}" data-doctor-name="${esc(doctor.name)}" aria-pressed="false">
                    <span class="avatar">${esc(String(doctor.name || "").slice(0, 1))}</span>
                    <span class="doctor__body">
                        <span class="doctor__name">${esc(doctor.name)}
                            <span class="tag tag-neutral">${esc(doctor.title || "医师")}</span>
                        </span>
                        <span class="doctor__exp">${esc(doctor.expertise || "")}</span>
                        <span class="doctor__meta">
                            ${next
                                ? `<span class="ok">最早 ${esc(shortDate(next.date))} ${esc(next.periodLabel)} · 余 ${esc(next.remaining)}</span>`
                                : '<span class="none">近期暂无号源</span>'}
                        </span>
                    </span>
                </button>
            `;
        }).join("");
        $("#doctorCard").scrollIntoView({block: "nearest", behavior: "smooth"});
    }

    async function selectDoctor(doctorId) {
        state.selectedDoctorId = Number(doctorId);
        $$("#doctorList .doctor").forEach((button) => {
            button.setAttribute("aria-pressed", String(Number(button.dataset.doctorId) === state.selectedDoctorId));
        });
        $("#slotCard").hidden = false;
        $("#credentialCard").hidden = true;
        setBookingStep("slot");
        const doctor = $$("#doctorList .doctor").find((button) => Number(button.dataset.doctorId) === state.selectedDoctorId);
        $("#slotDoctorName").textContent = doctor ? doctor.dataset.doctorName : "";
        $("#doctorCard").classList.add("is-compact");
        $("#doctorPicked").hidden = false;
        $("#doctorPickedName").textContent = doctor ? doctor.dataset.doctorName : "";
        $("#dateStrip").innerHTML = "";
        $("#scheduleList").innerHTML = skeleton(2);
        await loadSchedules(state.selectedDoctorId);
    }

    async function loadSchedules(doctorId) {
        const data = await api(`/api/schedules?doctorId=${encodeURIComponent(doctorId)}`).catch(error => {
            if (state.selectedDoctorId === Number(doctorId)) {
                $("#scheduleList").innerHTML = emptyState("号源加载失败，请更换医生或稍后重试");
            }
            throw error;
        });
        if (state.selectedDoctorId !== Number(doctorId)) return;
        const notice = $("#scheduleNotice");
        if (data.degraded) {
            notice.hidden = false;
            notice.innerHTML = `${icon("alert")}<span>${esc(data.notice || "号源服务降级")}（缓存更新时间：${esc(formatDateTime(data.cachedAt))}）</span>`;
        } else {
            notice.hidden = true;
        }
        const items = data.items || [];
        state.schedules.clear();
        items.forEach((item) => state.schedules.set(String(item.id), item));
        if (!items.length) {
            $("#dateStrip").innerHTML = "";
            $("#scheduleList").innerHTML = emptyState("暂无可预约号源");
            return;
        }
        const dates = Array.from(new Set(items.map((item) => item.date))).sort();
        const bookableDates = dates.filter((date) => items.some((item) => item.date === date && slotAvailable(item)));
        state.selectedDate = bookableDates[0] || dates[0];
        renderDateStrip(dates, items);
        renderSlots(items);
    }

    function renderDateStrip(dates, items) {
        const strip = $("#dateStrip");
        strip.innerHTML = dates.map((date) => {
            const dayItems = items.filter((item) => item.date === date);
            const remaining = dayItems.filter(slotAvailable).reduce((sum, item) => sum + item.remaining, 0);
            const past = dayItems.every((item) => slotReason(item) === "past");
            const stateText = remaining > 0 ? `余 ${remaining}` : past ? "已过时" : "约满";
            return `
                <button type="button" class="date-chip ${remaining > 0 ? "" : "is-full"}" data-date="${esc(date)}"
                        aria-pressed="${String(date === state.selectedDate)}">
                    <span class="date-chip__week">${esc(weekdayLabel(date))}</span>
                    <span class="date-chip__day">${esc(shortDate(date))}</span>
                    <span class="date-chip__state">${stateText}</span>
                </button>
            `;
        }).join("");
    }

    function slotReason(item) {
        if (item.ended) return "past";
        return item.bookable && item.remaining > 0 ? "ok" : "full";
    }

    function slotAvailable(item) {
        return slotReason(item) === "ok";
    }

    function slotHtml(item, dataAttr) {
        const reason = slotReason(item);
        const disabled = reason !== "ok";
        const few = !disabled && item.remaining <= 3;
        const showDate = dataAttr === "data-pick-schedule";
        const remain = reason === "past"
            ? `<span class="slot__remain">已过时</span>`
            : `<span class="slot__remain ${few ? "is-few" : ""}">${reason === "full" ? "不可约" : few ? "仅剩" : "剩余"}<b>${esc(item.remaining)}</b></span>`;
        return `
            <button type="button" class="slot" ${dataAttr}="${esc(item.id)}" ${disabled ? "disabled" : ""}>
                <span class="slot__period">${esc(item.periodLabel)}</span>
                <span class="slot__body">
                    <span class="slot__title">${showDate ? `${esc(item.date)} · ` : ""}${esc(item.doctorName)} · ${esc(item.regTypeLabel)}号</span>
                    <span class="slot__meta">${esc(item.location || "以院内指引为准")}</span>
                </span>
                ${remain}
            </button>
        `;
    }

    function renderSlots(items) {
        const container = $("#scheduleList");
        const dayItems = items.filter((item) => item.date === state.selectedDate);
        if (!dayItems.length) {
            container.innerHTML = emptyState("该日期暂无号源");
            return;
        }
        container.innerHTML = dayItems.map((item) => slotHtml(item, "data-schedule-id")).join("");
    }

    function openBookDialog(scheduleId) {
        const schedule = state.schedules.get(String(scheduleId));
        if (!schedule) {
            toast("号源信息已刷新，请重新选择", true);
            return;
        }
        if (state.emergencyRisk && !state.emergencyOverride) {
            $("#emergencyDialog").showModal();
            return;
        }
        state.selectedSchedule = schedule;
        state.bookingKey = randomKey();
        $("#bookSummary").innerHTML = `
            <div class="item">
                <div class="row" style="justify-content: space-between;">
                    <strong>${esc(schedule.date)} ${esc(schedule.periodLabel)}</strong>
                    <span class="tag tag-brand">${esc(schedule.regTypeLabel)}号</span>
                </div>
                <div class="small muted" style="margin-top: 4px;">
                    ${esc(schedule.deptName)} · ${esc(schedule.doctorName)}<br>
                    就诊地点：${esc(schedule.location || "以院内指引为准")} · 剩余 ${esc(schedule.remaining)}
                </div>
            </div>
        `;
        $("#bookVisitor").value = String(state.triageVisitorId || (state.visitors[0] && state.visitors[0].id) || "");
        $("#bookVisitor").disabled = state.triagePhase === "done";
        $("#bookingContext").textContent = state.triagePhase === "done"
            ? "已关联本次导诊。为家属预约请先切换问诊就诊人。"
            : "请核对就诊人和时段，时段开始后不可改约或退号。";
        $("#emergencyConfirmWrap").hidden = !state.emergencyOverride;
        $("#emergencyConfirm").checked = false;
        $("#bookDialog").showModal();
    }

    async function confirmBook() {
        const visitorId = Number($("#bookVisitor").value);
        if (!visitorId) {
            toast("请选择就诊人", true);
            return;
        }
        if (state.emergencyOverride && !$("#emergencyConfirm").checked) {
            toast("请先勾选确认已知晓急诊风险", true);
            return;
        }
        const button = $("#confirmBook");
        button.disabled = true;
        try {
            const data = await api("/api/appointments", {
                method: "POST",
                headers: {"Idempotency-Key": state.bookingKey},
                body: {
                    visitorId,
                    scheduleId: state.selectedSchedule.id,
                    triageSessionId: state.triagePhase === "done" ? state.triageSessionId : null,
                    emergencyOverrideConfirmed: state.emergencyOverride && $("#emergencyConfirm").checked,
                },
            });
            $("#bookDialog").close();
            renderCredential(data);
            if (state.triagePhase === "done") resetTriage();
            toast("预约成功，已生成就诊凭证");
            loadSchedules(state.selectedDoctorId).catch(handleError);
            loadAppointments().catch(handleError);
        } catch (error) {
            if (error.status === 409 && String(error.message).includes("急诊风险")) {
                state.emergencyOverride = true;
                $("#emergencyConfirmWrap").hidden = false;
                $("#emergencyDialog").showModal();
            }
            handleError(error);
        } finally {
            button.disabled = false;
        }
    }

    function renderCredential(appointment) {
        const card = $("#credentialCard");
        card.hidden = false;
        const triage = appointment.triage ? `
            <div class="note">
                ${icon("shield")}
                <span><strong>导诊记录：</strong>${esc(appointment.triage.deptFirst)} · ${esc(appointment.triage.urgencyLabel)}<br>
                <span class="xs">${esc(appointment.triage.reason || "")}</span></span>
            </div>` : "";
        const warning = appointment.warning
            ? `<div class="note note-warn">${icon("alert")}<span>${esc(appointment.warning)}</span></div>` : "";
        $("#credential").innerHTML = `
            <div class="ticket">
                <div class="ticket__head">
                    <div>
                        <div class="xs" style="opacity:.9;">就诊序号</div>
                        <div class="ticket__seq">${esc(appointment.seqNo)}</div>
                    </div>
                    <div style="text-align:right;">
                        <div class="xs" style="opacity:.9;">就诊时间</div>
                        <div style="font-weight:700;">${esc(appointment.date)} ${esc(appointment.periodLabel)}</div>
                    </div>
                </div>
                <div class="ticket__body">
                    <div class="ticket__row"><span>科室</span><span>${esc(appointment.deptName)}</span></div>
                    <div class="ticket__row"><span>医生</span><span>${esc(appointment.doctorName)}</span></div>
                    <div class="ticket__row"><span>就诊地点</span><span>${esc(appointment.location || "以院内指引为准")}</span></div>
                    <div class="ticket__row"><span>就诊人</span><span>${esc(appointment.visitorName)}</span></div>
                    <div class="ticket__row"><span>状态</span><span>${statusTag(appointment.status)}</span></div>
                    <div class="ticket__row"><span>预约单号</span><span class="num">${esc(appointment.id)}</span></div>
                </div>
                <div class="ticket__cut"></div>
                <div class="ticket__body">
                    ${triage}
                    ${warning}
                    <div class="row">
                        <button type="button" class="btn btn-ghost btn-sm" id="addCalendar">${icon("calendar", "ic-sm")}加入手机日历</button>
                        <button type="button" class="btn btn-soft btn-sm" data-quick="appointments">查看我的预约</button>
                    </div>
                </div>
            </div>
        `;
        $("#addCalendar").addEventListener("click", () => downloadCalendar(appointment));
        card.scrollIntoView({block: "nearest", behavior: "smooth"});
    }

    function downloadCalendar(appointment) {
        const date = String(appointment.date).replaceAll("-", "");
        const times = appointment.period === "AM" ? ["000000", "040000"] : ["060000", "093000"];
        const stamp = new Date().toISOString().replace(/[-:]/g, "").replace(/\.\d+Z$/, "Z");
        const escapeText = value => String(value || "").replace(/[\\;,]/g, "\\$&").replace(/[\r\n]+/g, "\\n");
        const lines = [
            "BEGIN:VCALENDAR",
            "VERSION:2.0",
            "PRODID:-//AI-TRIAGE//Appointment//CN",
            "BEGIN:VEVENT",
            `UID:appointment-${appointment.id}@ai-triage`,
            `DTSTAMP:${stamp}`,
            `DTSTART:${date}T${times[0]}Z`,
            `DTEND:${date}T${times[1]}Z`,
            `SUMMARY:就诊 ${escapeText(appointment.deptName)} ${escapeText(appointment.doctorName)}`,
            `LOCATION:${escapeText(appointment.location)}`,
            `DESCRIPTION:预约序号 ${appointment.seqNo}`,
            "END:VEVENT",
            "END:VCALENDAR",
        ];
        const blob = new Blob([lines.join("\r\n")], {type: "text/calendar;charset=utf-8"});
        const url = URL.createObjectURL(blob);
        const link = document.createElement("a");
        link.href = url;
        link.download = `就诊凭证-${appointment.date}.ics`;
        link.click();
        URL.revokeObjectURL(url);
    }

    async function jumpToBooking(deptId, deptName, doctorId) {
        switchTab("booking");
        if (!state.departmentsLoaded) await loadDepartments();
        await selectDept(deptId, deptName);
        if (doctorId) await selectDoctor(doctorId);
    }

    /* ---------------- 我的预约 ---------------- */

    const APPOINTMENT_FILTERS = [
        {key: "ALL", label: "全部"},
        {key: "BOOKED", label: "待就诊"},
        {key: "CHECKED_IN", label: "已签到"},
        {key: "CANCELLED", label: "已取消"},
        {key: "MISSED", label: "爽约"},
    ];

    function renderAppointmentFilters() {
        const box = $("#appointmentFilters");
        box.innerHTML = APPOINTMENT_FILTERS.map((filter) => `
            <button type="button" class="filter" data-filter="${filter.key}"
                    aria-pressed="${String(filter.key === state.appointmentFilter)}">${filter.label}</button>
        `).join("");
    }

    const loadAppointments = portal.withRetry("#appointmentList", fetchAppointments);

    async function fetchAppointments() {
        const container = $("#appointmentList");
        if (!state.appointments.length) container.innerHTML = skeleton(2);
        const request = ++state.appointmentRequest;
        const appointments = await api("/api/appointments");
        if (request !== state.appointmentRequest) return;
        state.appointments = appointments;
        renderAppointmentFilters();
        renderAppointments();
        renderHome();
    }

    function renderAppointments() {
        const container = $("#appointmentList");
        const list = state.appointmentFilter === "ALL"
            ? state.appointments
            : state.appointments.filter((item) => item.status === state.appointmentFilter);
        if (!list.length) {
            container.innerHTML = emptyState(state.appointmentFilter === "ALL" ? "暂无预约记录" : "该状态下暂无预约");
            return;
        }
        container.innerHTML = list.map((appointment) => {
            const triage = appointment.triage ? `
                <div class="note">
                    ${icon("shield")}
                    <span><strong>导诊：</strong>${esc(appointment.triage.deptFirst)} · ${urgencyTag(appointment.triage.urgency, appointment.triage.urgencyLabel)}
                    <br><span class="xs">${esc(appointment.triage.reason || "")}</span></span>
                </div>` : "";
            const followUp = appointment.followUp ? `
                <div class="note note-warn">
                    ${icon("info")}
                    <span><strong>医师复诊建议：</strong>${esc(appointment.followUp.advice || "")}
                    ${appointment.followUp.nextVisitHint ? `<span class="xs">（建议时间：${esc(appointment.followUp.nextVisitHint)}）</span>` : ""}</span>
                </div>` : "";
            const actions = [];
            if (appointment.canCheckin) {
                actions.push(`<button type="button" class="btn btn-sm" data-action="checkin" data-id="${esc(appointment.id)}">签到</button>`);
            }
            if (appointment.canChange) {
                actions.push(`<button type="button" class="btn btn-ghost btn-sm" data-action="reschedule" data-id="${esc(appointment.id)}">改约</button>`);
                actions.push(`<button type="button" class="btn btn-ghost btn-sm" data-action="cancel" data-id="${esc(appointment.id)}">退号</button>`);
            }
            if (appointment.suspended) {
                actions.push(`<button type="button" class="btn btn-soft btn-sm" data-action="rebook" data-id="${appointment.id}">重新预约本科室</button>`);
            }
            if (appointment.followUp) {
                actions.push(`<button type="button" class="btn btn-soft btn-sm" data-action="followup" data-id="${esc(appointment.id)}">复诊预约</button>`);
            }
            return `<div class="appt">
                <div class="appt__head">
                    <div>
                        <div class="appt__title">${esc(appointment.date)} ${esc(appointment.periodLabel)} · ${esc(appointment.deptName)}</div>
                        <div class="appt__meta">${esc(appointment.doctorName)} · 就诊人 ${esc(appointment.visitorName)} · 序号 ${esc(appointment.seqNo)}</div>
                        <div class="appt__meta">${esc(appointment.location || "以院内指引为准")} · 单号 ${esc(appointment.id)}</div>
                    </div>
                    ${statusTag(appointment.status)}
                </div>
                ${appointment.suspended ? '<div class="note note-warn">因停诊取消，不计爽约。可重新选择同科室的号源。</div>' : ""}
                ${appointment.queueNo ? `<strong class="tag tag-brand">候诊号 ${esc(appointment.queueNo)}</strong>` : ""}
                ${triage}
                ${followUp}
                ${actions.length ? `<div class="appt__actions">${actions.join("")}</div>` : ""}
            </div>`;
        }).join("");
    }

    async function cancelAppointment(id) {
        const item = state.appointments.find(a => String(a.id) === id);
        if (!item || !window.confirm(`确认退掉 ${item.visitorName} 在 ${item.date} ${item.periodLabel} 的${item.deptName}预约？退号后号源立即释放。`)) return;
        await api(`/api/appointments/${id}`, {method: "DELETE"});
        toast("退号成功");
        await loadAppointments();
    }

    async function checkinAppointment(id) {
        const data = await api(`/api/appointments/${id}/checkin`, {method: "POST", body: {channel: "ONLINE"}});
        toast(`签到成功，候诊序号 ${data.queueNo}`);
        await loadAppointments();
    }

    function scheduleOptionHtml(item) {
        return slotHtml(item, "data-pick-schedule");
    }

    async function openReschedule(id) {
        const appointment = state.appointments.find((item) => Number(item.id) === Number(id));
        if (!appointment) return;
        state.rescheduleAppointment = appointment;
        $("#rescheduleHint").textContent = `${appointment.date} ${appointment.periodLabel} ${appointment.deptName} ${appointment.doctorName}，请选择同科室新号源。`;
        $("#rescheduleSchedules").innerHTML = skeleton(2);
        $("#rescheduleDialog").showModal();
        const data = await api(`/api/schedules?deptId=${encodeURIComponent(appointment.deptId)}`);
        if (state.rescheduleAppointment !== appointment) return;
        const items = (data.items || []).filter((item) => slotAvailable(item)
            && Number(item.id) !== Number(appointment.scheduleId));
        $("#rescheduleSchedules").innerHTML = items.length
            ? items.map(scheduleOptionHtml).join("")
            : emptyState("该科室暂无可改约号源");
    }

    async function doReschedule(scheduleId) {
        const appointment = state.rescheduleAppointment;
        if (!appointment) return;
        await api(`/api/appointments/${appointment.id}/reschedule`, {
            method: "PUT",
            body: {scheduleId: Number(scheduleId)},
        });
        $("#rescheduleDialog").close();
        toast("改约成功");
        await loadAppointments();
    }

    async function openFollowUp(id) {
        const appointment = state.appointments.find((item) => Number(item.id) === Number(id));
        if (!appointment) return;
        state.followUpAppointment = appointment;
        $("#followUpAdvice").innerHTML = `${icon("info")}<span>${appointment.followUp ? `医师建议：${esc(appointment.followUp.advice || "")}` : ""}</span>`;
        $("#followUpSchedules").innerHTML = skeleton(2);
        $("#followUpDialog").showModal();
        const data = await api(`/api/schedules?deptId=${encodeURIComponent(appointment.deptId)}`);
        if (state.followUpAppointment !== appointment) return;
        const items = (data.items || []).filter(slotAvailable);
        $("#followUpSchedules").innerHTML = items.length
            ? items.map(scheduleOptionHtml).join("")
            : emptyState("该科室暂无可约号源");
    }

    async function doFollowUp(scheduleId) {
        const appointment = state.followUpAppointment;
        if (!appointment) return;
        await api("/api/follow-ups", {
            method: "POST",
            headers: {"Idempotency-Key": `FOLLOWUP-${appointment.id}-${scheduleId}-${randomKey()}`},
            body: {appointmentId: appointment.id, scheduleId: Number(scheduleId)},
        });
        $("#followUpDialog").close();
        toast("复诊预约成功");
        await loadAppointments();
    }

    /* ---------------- 报告 ---------------- */

    function parseRange(text) {
        const match = String(text || "").match(/(-?\d+(?:\.\d+)?)\s*[-~至]\s*(-?\d+(?:\.\d+)?)/);
        if (!match) return null;
        const min = parseFloat(match[1]);
        const max = parseFloat(match[2]);
        return max > min ? {min, max} : null;
    }

    function rangeBar(value, rangeText, abnormal) {
        const range = parseRange(rangeText);
        const numeric = parseFloat(String(value).replace(/[^\d.-]/g, ""));
        if (!range || Number.isNaN(numeric)) return "";
        const pad = (range.max - range.min) * 0.25;
        const low = range.min - pad;
        const high = range.max + pad;
        const pct = (x) => Math.max(0, Math.min(100, ((x - low) / (high - low)) * 100));
        return `<div class="range-bar ${abnormal ? "is-abnormal" : ""}" aria-hidden="true">
            <span class="range-bar__span" style="left:${pct(range.min)}%;width:${pct(range.max) - pct(range.min)}%"></span>
            <span class="range-bar__dot" style="left:${pct(numeric)}%"></span>
        </div>`;
    }

    const loadReports = portal.withRetry("#reportList", fetchReports);

    async function fetchReports() {
        const select = $("#reportVisitor");
        if (!select.value && state.visitors[0]) select.value = String(state.visitors[0].id);
        const visitorId = Number(select.value);
        state.reportVisitorId = visitorId;
        const container = $("#reportList");
        if (!visitorId) {
            container.innerHTML = emptyState("请先绑定就诊人");
            return;
        }
        container.innerHTML = skeleton(2);
        $("#reportDetailCard").hidden = true;
        $("#reportReadingCard").hidden = true;
        state.selectedReportId = null;
        const reports = await api(`/api/reports?visitorId=${encodeURIComponent(visitorId)}`);
        if (visitorId !== state.reportVisitorId) return;
        if (!reports.length) {
            container.innerHTML = emptyState("暂无已发布报告");
            return;
        }
        container.innerHTML = reports.map((report) => `
            <button type="button" class="report-card" data-report-id="${esc(report.id)}" aria-pressed="false">
                <span class="avatar ${report.abnormalFlag ? "" : "avatar-ok"}">${icon("doc")}</span>
                <span class="report-card__body">
                    <span class="report-card__title">${esc(report.type)}
                        ${report.abnormalFlag ? '<span class="tag tag-danger">有异常项</span>' : '<span class="tag tag-ok">未见异常</span>'}
                    </span>
                    <span class="report-card__meta">${esc(formatDateTime(report.publishedAt))} · 报告医师 ${esc(report.doctorName || "")} · 解读${report.readingAvailable ? "可查看" : "暂不可用"}</span>
                </span>
                ${icon("chevron", "ic-sm muted")}
            </button>
        `).join("");
    }

    async function loadReportDetail(reportId) {
        state.selectedReportId = Number(reportId);
        $$("#reportList .report-card").forEach((button) => {
            button.setAttribute("aria-pressed", String(Number(button.dataset.reportId) === state.selectedReportId));
        });
        const card = $("#reportDetailCard");
        card.hidden = false;
        $("#reportReadingCard").hidden = true;
        $("#reportDetail").innerHTML = skeleton(2);
        const report = await api(`/api/reports/${reportId}`);
        if (Number(reportId) !== state.selectedReportId) return;
        const items = report.items || [];
        const abnormalCount = items.filter((item) => item.abnormal).length;
        const summary = !items.length ? '<div class="note note-warn">项目数据暂不可用，请核对原始报告。</div>'
            : items.some(item => item.needsReview) ? '<div class="note note-warn">部分结果与参考范围标记不一致，请联系医师核对。</div>'
            : abnormalCount
            ? `<div class="abnormal-summary">${icon("alert")}<span>共 ${items.length} 项，其中 ${abnormalCount} 项超出参考范围，请以医师解读为准</span></div>`
            : `<div class="note" style="margin-bottom: var(--sp-3);">${icon("check")}<span>共 ${items.length} 项，均在参考范围内</span></div>`;
        const rows = items.map((item) => `
            <tr>
                <td data-label="项目">${esc(item.name)}</td>
                <td data-label="结果">
                    <span class="result-value ${item.abnormal ? "is-abnormal" : ""}">${esc(item.value)} ${esc(item.unit || "")}</span>
                    ${rangeBar(item.value, item.referenceRange, item.abnormal)}
                </td>
                <td data-label="参考区间" class="muted">${esc(item.referenceRange || "—")}</td>
                <td data-label="提示">${item.abnormal
                    ? `<span class="tag tag-danger">异常 · ${esc(item.abnormalText || "超出参考范围")}</span>`
                    : item.needsReview ? '<span class="tag tag-warn">待核对</span>' : '<span class="tag tag-ok">正常</span>' }</td>
            </tr>
        `).join("");
        $("#reportDetail").innerHTML = `
            ${report.criticalAlert ? `<div class="note note-danger">${esc(report.criticalAlert)}</div>` : ""}
            ${summary}
            <div class="table-wrap">
                <table class="report-table">
                    <thead><tr><th>项目</th><th>结果</th><th>参考区间</th><th>提示</th></tr></thead>
                    <tbody>${rows}</tbody>
                </table>
            </div>
            <p class="small" style="margin-top: var(--sp-3);"><strong>结论文本：</strong>${esc(report.conclusion || "")}</p>
            <p class="xs muted" style="margin-top: var(--sp-2);">报告类型 ${esc(report.type)} · 报告医师 ${esc(report.doctorName || "")} · 发布时间 ${esc(formatDateTime(report.publishedAt))}</p>
            <button type="button" class="btn btn-block" id="viewReading" style="margin-top: var(--sp-3);">查看通俗解读</button>
        `;
        $("#viewReading").addEventListener("click", () => loadReading(reportId).catch(handleError));
        card.scrollIntoView({block: "nearest", behavior: "smooth"});
    }

    async function loadReading(reportId) {
        const reading = await api(`/api/reports/${reportId}/reading`);
        if (Number(reportId) !== state.selectedReportId) return;
        const card = $("#reportReadingCard");
        card.hidden = false;
        if (!reading.available) {
            $("#reportReading").innerHTML = `<div class="note note-warn">${icon("alert")}<span>${esc(reading.message || "解读暂不可用")}</span></div>`;
        } else {
            const critical = reading.criticalAlert
                ? `<div class="note note-danger">${icon("alert")}<span>${esc(reading.criticalAlert)}</span></div>` : "";
            $("#reportReading").innerHTML = `
                ${critical}
                <div class="reading">
                    <p>${esc(reading.summary || "")}</p>
                    <p>${esc(reading.abnormalNotes || "")}</p>
                </div>
                <p class="xs muted" style="margin-top: var(--sp-2);">解读仅帮助理解异常指标，不构成诊断；${esc(reading.disclaimer || "请以医师诊断为准")}</p>
            `;
        }
        card.scrollIntoView({block: "nearest", behavior: "smooth"});
    }

    /* ---------------- 关怀模式 ---------------- */

    function setupElderMode() {
        const button = $("#elderToggle");
        const apply = (on) => {
            document.documentElement.classList.toggle("elder", on);
            button.setAttribute("aria-pressed", String(on));
            button.textContent = on ? "已开启" : "开启";
            try {
                localStorage.setItem("aitriage-elder", on ? "1" : "0");
            } catch (ignored) {
                // 隐私模式下本地存储不可用，仅本次会话生效
            }
        };
        let saved = false;
        try {
            saved = localStorage.getItem("aitriage-elder") === "1";
        } catch (ignored) {
            saved = false;
        }
        apply(saved);
        button.addEventListener("click", () => apply(!document.documentElement.classList.contains("elder")));
    }

    /* ---------------- 语音输入 ---------------- */

    function setupVoiceInput() {
        const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;
        const button = $("#voiceBtn");
        if (!SpeechRecognition) {
            button.disabled = true;
            $("#voiceHint").hidden = false;
            return;
        }
        const recognition = new SpeechRecognition();
        recognition.lang = "zh-CN";
        recognition.interimResults = false;
        recognition.maxAlternatives = 1;
        recognition.addEventListener("result", (event) => {
            const text = event.results[0][0].transcript;
            const input = $("#answerInput");
            input.value = input.value ? `${input.value} ${text}` : text;
            input.focus();
        });
        recognition.addEventListener("error", () => toast("语音识别失败，请使用文字输入", true));
        button.addEventListener("click", () => {
            try {
                recognition.start();
                toast("正在聆听，请描述症状");
            } catch (error) {
                toast("语音识别正在运行或不可用", true);
            }
        });
    }

    /* ---------------- 事件绑定 ---------------- */

    function bindEvents() {
        $$("nav.tabbar button").forEach((button) => {
            button.addEventListener("click", () => switchTab(button.dataset.tab));
        });

        document.addEventListener("click", (event) => {
            const go = event.target.closest("[data-go]");
            if (go) {
                event.preventDefault();
                switchTab(go.dataset.go);
                return;
            }
            const quick = event.target.closest("[data-quick]");
            if (quick) {
                const target = quick.dataset.quick;
                if (target === "depts") {
                    switchTab("booking");
                } else {
                    openMine(target);
                }
            }
        });

        $("#composer").addEventListener("submit", (event) => {
            event.preventDefault();
            submitComposer();
        });

        $("#answerInput").addEventListener("keydown", (event) => {
            if (event.key === "Enter" && !event.shiftKey && !event.isComposing) {
                event.preventDefault();
                submitComposer();
            }
        });

        $("#options").addEventListener("click", (event) => {
            const button = event.target.closest("[data-option]");
            if (!button) return;
            submitComposer(button.dataset.option);
        });

        $("#restartTriage").addEventListener("click", () => resetTriage());

        $("#triageResult").addEventListener("click", (event) => {
            const button = event.target.closest("[data-triage-doctor]");
            if (!button) return;
            linkTriageToBooking({deptFirst: {name: state.triageDeptName}, urgencyLabel: ""});
            jumpToBooking(state.triageDeptId, state.triageDeptName, button.dataset.triageDoctor).catch(handleError);
        });

        $("#triageVisitor").addEventListener("change", (event) => {
            if (state.triageSessionId && !window.confirm("切换就诊人将清空当前页面的问诊内容，是否继续？")) {
                event.target.value = String(state.triageVisitorId);
                return;
            }
            resetTriage();
            state.triageVisitorId = Number(event.target.value);
            $("#bookVisitor").value = String(state.triageVisitorId);
        });

        $("#confirmEmergencyBooking").addEventListener("click", () => {
            $("#emergencyDialog").close();
            state.emergencyOverride = true;
            $("#emergencyConfirmWrap").hidden = false;
            $("#emergencyConfirm").checked = false;
            const notice = $("#triageLinkNotice");
            notice.hidden = false;
            notice.innerHTML = `${icon("alert")}<span>已选择继续预约门诊。请在预约提交时再次勾选确认，系统将写入审计记录。</span>`;
            if ($("#bookDialog").open) {
                toast("请勾选“我已了解急诊风险”后重新提交预约");
            } else {
                switchTab("booking");
                toast("请选择号源，并在提交前再次确认急诊风险");
            }
        });

        $("#confirmBook").addEventListener("click", () => confirmBook());

        $("#deptSearch").addEventListener("input", (event) => renderDepartments(event.target.value));

        $("#changeDept").addEventListener("click", () => {
            state.selectedDeptId = null;
            state.selectedDoctorId = null;
            $("#deptCard").classList.remove("is-compact");
            $("#deptPicked").hidden = true;
            $("#doctorCard").hidden = true;
            $("#doctorCard").classList.remove("is-compact");
            $("#doctorPicked").hidden = true;
            $("#slotCard").hidden = true;
            $("#credentialCard").hidden = true;
            $$("#deptTree .dept-btn").forEach((button) => button.setAttribute("aria-pressed", "false"));
            setBookingStep("dept");
        });

        $("#changeDoctor").addEventListener("click", () => {
            state.selectedDoctorId = null;
            $("#doctorCard").classList.remove("is-compact");
            $("#doctorPicked").hidden = true;
            $("#slotCard").hidden = true;
            $("#credentialCard").hidden = true;
            $$("#doctorList .doctor").forEach((button) => button.setAttribute("aria-pressed", "false"));
            setBookingStep("doctor");
        });

        $("#deptTree").addEventListener("click", (event) => {
            const button = event.target.closest("[data-dept-id]");
            if (!button) return;
            selectDept(button.dataset.deptId, button.dataset.deptName).catch(handleError);
        });

        $("#doctorList").addEventListener("click", (event) => {
            const button = event.target.closest("[data-doctor-id]");
            if (!button) return;
            selectDoctor(button.dataset.doctorId).catch(handleError);
        });

        $("#dateStrip").addEventListener("click", (event) => {
            const button = event.target.closest("[data-date]");
            if (!button) return;
            state.selectedDate = button.dataset.date;
            $$("#dateStrip .date-chip").forEach((chip) => {
                chip.setAttribute("aria-pressed", String(chip.dataset.date === state.selectedDate));
            });
            renderSlots(Array.from(state.schedules.values()));
        });

        $("#scheduleList").addEventListener("click", (event) => {
            const button = event.target.closest("[data-schedule-id]");
            if (!button || button.disabled) return;
            openBookDialog(button.dataset.scheduleId);
        });

        $$(".segmented button").forEach((button) => {
            button.addEventListener("click", () => switchSub(button.dataset.sub));
        });

        $("#refreshAppointments").addEventListener("click", () => loadAppointments().catch(handleError));
        $("#appointmentFilters").addEventListener("click", (event) => {
            const button = event.target.closest("[data-filter]");
            if (!button) return;
            state.appointmentFilter = button.dataset.filter;
            renderAppointmentFilters();
            renderAppointments();
        });

        const handleAppointmentAction = (event) => {
            const button = event.target.closest("[data-action]");
            if (!button) return;
            const {id, action} = button.dataset;
            if (action === "rebook") {
                const item = state.appointments.find(a => String(a.id) === id);
                if (state.triageSessionId && item.visitorId !== state.triageVisitorId) {
                    toast("请先在问诊页切换到对应就诊人", true);
                    return;
                }
                state.triageVisitorId = item.visitorId;
                $("#triageVisitor").value = String(item.visitorId);
                jumpToBooking(item.deptId, item.deptName).catch(handleError);
            }
            if (action === "cancel") cancelAppointment(id).catch(handleError);
            if (action === "checkin") checkinAppointment(id).catch(handleError);
            if (action === "reschedule") openReschedule(id).catch(handleError);
            if (action === "followup") openFollowUp(id).catch(handleError);
        };
        $("#appointmentList").addEventListener("click", handleAppointmentAction);
        $("#homeNext").addEventListener("click", handleAppointmentAction);

        async function submitSelectedSlot(event, action, appointment, submit) {
            const button = event.target.closest("[data-pick-schedule]");
            if (!button || button.disabled || !appointment || state.submitting) return;
            const time = button.querySelector(".slot__period").textContent;
            const title = button.querySelector(".slot__title").textContent;
            if (!window.confirm(`为 ${appointment.visitorName} 确认${action}？\n${title}（${time}）`)) return;
            state.submitting = true;
            button.disabled = true;
            try {
                await submit(button.dataset.pickSchedule);
            } catch (error) {
                handleError(error);
            } finally {
                state.submitting = false;
                button.disabled = false;
            }
        }
        $("#rescheduleSchedules").addEventListener("click", (event) => {
            submitSelectedSlot(event, "改约", state.rescheduleAppointment, doReschedule);
        });

        $("#followUpSchedules").addEventListener("click", (event) => {
            submitSelectedSlot(event, "复诊预约", state.followUpAppointment, doFollowUp);
        });

        $("#refreshReports").addEventListener("click", () => loadReports().catch(handleError));
        $("#reportVisitor").addEventListener("change", () => {
            state.reportVisitorId = Number($("#reportVisitor").value);
            loadReports().catch(handleError);
        });
        $("#reportList").addEventListener("click", (event) => {
            const button = event.target.closest("[data-report-id]");
            if (!button) return;
            loadReportDetail(button.dataset.reportId).catch(handleError);
        });

        $("#bindVisitor").addEventListener("click", () => bindVisitor());

        $$("[data-close-dialog]").forEach((button) => {
            button.addEventListener("click", () => {
                const dialog = document.getElementById(button.dataset.closeDialog);
                if (dialog) dialog.close();
            });
        });
    }

    /* ---------------- 启动 ---------------- */

    async function init() {
        bindEvents();
        setupVoiceInput();
        setupElderMode();
        resetTriage();
        renderAppointmentFilters();
        $("#appointmentList").innerHTML = skeleton(2);
        try {
            await loadVisitors();
            state.patientName = state.visitors.find(v => v.relation === "SELF")?.name || "患者";
            $("#accountAvatar").textContent = state.patientName.slice(0, 1);
            $("#accountName").textContent = state.patientName;
            await Promise.all([
                loadDepartments().catch(handleError),
                loadAppointments().catch(handleError),
            ]);
            renderHome();
        } catch (error) {
            handleError(error);
        }
    }

    portal.start(init);
})();
