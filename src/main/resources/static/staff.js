(() => {
    "use strict";

    const $ = (selector, root = document) => root.querySelector(selector);
    const $$ = (selector, root = document) => Array.from(root.querySelectorAll(selector));

    const state = {
        role: "DOCTOR",
        departments: [],
        appointments: [],
        adviceAppointment: null,
    };

    const STATUS_LABEL = {BOOKED: "已预约", CHECKED_IN: "已签到", CANCELLED: "已取消", MISSED: "爽约"};
    const STATUS_TAG = {BOOKED: "tag-brand", CHECKED_IN: "tag-ok", CANCELLED: "tag-neutral", MISSED: "tag-warn"};
    const SCHEDULE_STATUS_LABEL = {OPEN: "开放", SUSPENDED: "停诊", CLOSED: "关闭"};
    const SCHEDULE_STATUS_TAG = {OPEN: "tag-ok", SUSPENDED: "tag-warn", CLOSED: "tag-neutral"};
    const URGENCY_TAG = {EMERGENCY: "tag-danger", URGENT: "tag-warn", NORMAL: "tag-ok"};
    const SOURCE_LABEL = {
        ONLINE: "线上自助",
        TRIAGE: "导诊推荐",
        COUNTER: "分诊台代约",
        FOLLOW_UP: "复诊",
        EMERGENCY_OVERRIDE: "急诊二次确认",
    };
    const PAGE_TITLE = {
        schedules: "排班与号源",
        patients: "预约患者",
        reports: "报告查看",
        stats: "统计报表",
        config: "接口与模型配置",
    };

    const ICON = {
        info: '<svg class="ic" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 11v5M12 8v.5"/></svg>',
        alert: '<svg class="ic" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 4l9 16H3zM12 10v4M12 17.5v.5"/></svg>',
        shield: '<svg class="ic" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3l8 3v6c0 5-3.4 8.2-8 9-4.6-.8-8-4-8-9V6z"/></svg>',
        chevron: '<svg class="ic ic-sm muted" viewBox="0 0 24 24" aria-hidden="true"><path d="M9 6l6 6-6 6"/></svg>',
        doc: '<svg class="ic" viewBox="0 0 24 24" aria-hidden="true"><path d="M7 3h7l5 5v13H7zM14 3v5h5M10 13h7M10 17h5"/></svg>',
    };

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

    function skeleton(count = 3) {
        return Array.from({length: count}, () => `<div class="skeleton skeleton-card"></div>`).join("");
    }

    function emptyState(text) {
        return `<div class="empty">
            <span class="empty-badge">${ICON.info}</span>
            <span>${esc(text)}</span>
        </div>`;
    }

    function statusTag(status) {
        return `<span class="tag ${STATUS_TAG[status] || "tag-neutral"}">${esc(STATUS_LABEL[status] || status)}</span>`;
    }

    function urgencyTag(urgency, label) {
        return `<span class="tag ${URGENCY_TAG[urgency] || "tag-neutral"}">${esc(label || urgency)}</span>`;
    }

    function allowedTabs() {
        if (state.role === "DOCTOR") return ["schedules", "patients", "reports", "stats"];
        if (state.role === "NURSE") return ["schedules", "patients", "stats"];
        if (state.role === "MANAGER") return ["schedules", "patients", "stats"];
        return ["stats", "config"];
    }

    function applyRole() {
        const allowed = allowedTabs();
        $$(".side__nav button").forEach((button) => {
            button.hidden = !allowed.includes(button.dataset.tab);
        });
        $("#deptFilterWrap").hidden = state.role === "DOCTOR";
        const notices = {
            DOCTOR: "当前为医师角色：仅可见本人排班、本人接诊患者的预约与报告；可填写复诊建议。",
            NURSE: "当前为分诊台角色：可查询本院预约、协助现场签到；不可查看报告内容。",
            MANAGER: "当前为门诊管理角色：可管理号源与停诊、查询预约与统计；不可查看报告内容。",
            ADMIN: "当前为系统管理员角色：可查看统计与接口/模型配置；不可查看患者病历与报告内容。",
        };
        $("#roleNotice").innerHTML = `${ICON.shield}<span>${esc(notices[state.role])}</span>`;
    }

    function activateTab(name) {
        if (!allowedTabs().includes(name)) return;
        $$(".side__nav button").forEach((button) => {
            if (button.dataset.tab === name) {
                button.setAttribute("aria-current", "page");
            } else {
                button.removeAttribute("aria-current");
            }
        });
        $$(".panel").forEach((panel) => {
            panel.hidden = panel.id !== `panel-${name}`;
        });
        $("#pageTitle").textContent = PAGE_TITLE[name] || "";
        if (name === "schedules") loadSchedules().catch(handleError);
        if (name === "patients") loadAppointments().catch(handleError);
        if (name === "reports") loadReports().catch(handleError);
        if (name === "stats") loadStats().catch(handleError);
    }

    async function loadDepartments() {
        const tree = await api("/api/departments/tree");
        const leaves = [];
        const walk = (nodes) => {
            nodes.forEach((node) => {
                if (node.children && node.children.length) {
                    walk(node.children);
                } else {
                    leaves.push(node);
                }
            });
        };
        walk(tree);
        state.departments = leaves;
        $("#staffDept").innerHTML = `<option value="">全部科室</option>` + leaves.map((dept) =>
            `<option value="${esc(dept.id)}">${esc(dept.name)}</option>`
        ).join("");
    }

    const loadSchedules = portal.withRetry("#staffScheduleList", fetchSchedules);

    async function fetchSchedules() {
        const container = $("#staffScheduleList");
        container.innerHTML = skeleton(3);
        const date = $("#staffDate").value;
        const queryId = state.scheduleQuery = Symbol();
        if (state.role === "DOCTOR") {
            const from = date || todayString();
            const toDate = new Date(`${from}T00:00:00`);
            toDate.setDate(toDate.getDate() + 13);
            const pad = (n) => String(n).padStart(2, "0");
            const to = `${toDate.getFullYear()}-${pad(toDate.getMonth() + 1)}-${pad(toDate.getDate())}`;
            const data = await api(`/api/doctor/schedules?from=${from}&to=${to}`);
            if (queryId !== state.scheduleQuery) return;
            let html = "";
            if (data.degraded) {
                html += `<div class="note note-warn" style="margin-bottom: var(--sp-3);">${ICON.alert}<span>${esc(data.notice || "号源服务降级")}（缓存更新时间：${esc(formatDateTime(data.cachedAt))}）</span></div>`;
            }
            html += renderScheduleTable(data.items || [], false);
            container.innerHTML = html;
            return;
        }
        const deptId = $("#staffDept").value;
        const query = [];
        if (deptId) query.push(`deptId=${encodeURIComponent(deptId)}`);
        if (date) query.push(`date=${encodeURIComponent(date)}`);
        const data = await api(`/api/schedules${query.length ? `?${query.join("&")}` : ""}`);
        if (queryId !== state.scheduleQuery) return;
        let html = "";
        if (data.degraded) {
            html += `<div class="note note-warn" style="margin-bottom: var(--sp-3);">${ICON.alert}<span>${esc(data.notice || "号源服务降级")}（缓存更新时间：${esc(formatDateTime(data.cachedAt))}）</span></div>`;
        }
        html += renderScheduleTable(data.items || [], state.role === "MANAGER");
        container.innerHTML = html;
    }

    function renderScheduleTable(items, allowSuspend) {
        state.slots = new Map(items.map(item => [String(item.id), item]));
        if (!items.length) {
            return emptyState("暂无号源");
        }
        const rows = items.map((item) => {
            const ratio = item.quota > 0 ? Math.min(100, Math.round((item.booked / item.quota) * 100)) : 0;
            return `
                <tr>
                    <td class="cell-strong">${esc(item.date)} ${esc(item.periodLabel)}</td>
                    <td>${esc(item.deptName || "")}<span class="cell-sub">${esc(item.doctorName || "")}</span></td>
                    <td>${esc(item.regTypeLabel || "")}</td>
                    <td class="num">
                        <span class="cell-strong">${esc(item.booked)}/${esc(item.quota)}</span>
                        <span class="meter" aria-hidden="true"><span class="meter__fill" style="width:${ratio}%"></span></span>
                    </td>
                    <td>${esc(item.location || "")}</td>
                    <td>${item.ended ? '<span class="tag tag-neutral">已结束</span>' :
                        `<span class="tag ${SCHEDULE_STATUS_TAG[item.status] || "tag-neutral"}">${esc(SCHEDULE_STATUS_LABEL[item.status] || item.status)}</span>`}</td>
                    <td>${allowSuspend && !item.ended ? `<div class="schedule-actions">
                        <button type="button" class="btn btn-ghost btn-sm" data-quota="${item.id}">调量</button>
                        ${item.status === "OPEN" ? `<button type="button" class="btn btn-ghost btn-sm suspend" data-suspend-id="${item.id}">停诊</button>`
                            : `<button type="button" class="btn btn-sm" data-reopen="${item.id}">恢复</button>`}
                    </div>` : "—"}</td>
                </tr>
            `;
        }).join("");
        return `<div class="table-wrap"><table>
            <thead><tr><th>时间</th><th>科室 / 医师</th><th>号别</th><th class="num">已约 / 总量</th><th>地点</th><th>状态</th><th>操作</th></tr></thead>
            <tbody>${rows}</tbody>
        </table></div>`;
    }

    function scheduleSummary(item) {
        return `${item.date} ${item.periodLabel} · ${item.deptName} ${item.doctorName} · 已约 ${item.booked} 人`;
    }

    function editQuota(id) {
        const item = state.slots.get(id);
        $("#quotaForm").dataset.id = id;
        $("#quotaSummary").textContent = scheduleSummary(item);
        $("#quotaInput").min = item.booked;
        $("#quotaInput").value = item.quota;
        $("#quotaDialog").showModal();
    }

    async function updateSlot(id, body) {
        const data = await api(`/api/schedules/${id}`, {method: "PUT", body});
        $("#quotaDialog").close();
        $("#scheduleFeedback").textContent = "";
        toast(data.notice);
        await loadSchedules();
    }

    async function suspendSchedule(id) {
        if (!window.confirm(scheduleSummary(state.slots.get(id)) + "\n确认停诊？该时段未签到预约将取消，已签到的患者需现场协调。")) return;
        const data = await api(`/api/schedules/${id}`, {method: "PUT", body: {status: "SUSPENDED"}});
        const affected = data.affected || [];
        const alternatives = data.alternatives || [];
        toast(`停诊完成，已生成通知记录，共涉及 ${affected.length} 名已约患者`);
        const detail = `
            <div class="note note-warn" style="margin-bottom: var(--sp-3);">
                ${ICON.alert}
                <span>${esc(data.notice || "")}
                <br>受影响预约：${affected.length ? affected.map((item) => `${esc(item.visitorName)}（序号 ${esc(item.seqNo)}）`).join("、") : "无"}
                <br>可选改约号源：${alternatives.length
                    ? alternatives.map((item) => `${esc(item.date)} ${esc(item.periodLabel)} ${esc(item.doctorName)}`).join("；")
                    : "暂无"}</span>
            </div>`;
        $("#scheduleFeedback").innerHTML = detail;
        await loadSchedules();
    }

    const loadAppointments = portal.withRetry("#staffAppointmentList", fetchAppointments);

    async function fetchAppointments() {
        const container = $("#staffAppointmentList");
        container.innerHTML = skeleton(3);
        const appointments = await api("/api/appointments");
        state.appointments = appointments;
        fillReportVisitors();
        renderPatients();
    }

    function renderPatients() {
        const container = $("#staffAppointmentList");
        const query = $("#patientSearch").value.trim();
        const status = $("#patientStatus").value;
        const appointments = state.appointments.filter(item =>
            (!status || item.status === status) && (!query || String(item.id) === query
            || item.visitorName?.includes(query) || item.deptName?.includes(query)));
        $("#patientCount").textContent = `共 ${appointments.length} 条预约`;
        if (!appointments.length) {
            container.innerHTML = emptyState("暂无匹配预约");
            return;
        }
        container.innerHTML = appointments.map((appointment) => {
            const triage = appointment.triage ? `
                <div class="note">
                    ${ICON.shield}
                    <span><strong>主诉：</strong>${esc(appointment.triage.chiefComplaint || "")}<br>
                    <strong>导诊：</strong>${esc(appointment.triage.deptFirst)} · ${urgencyTag(appointment.triage.urgency, appointment.triage.urgencyLabel)}
                    <br><span class="xs">${esc(appointment.triage.reason || "")}</span>
                    ${(appointment.triage.ruleHits || []).length
                        ? `<br><span class="xs muted">规则：${appointment.triage.ruleHits.map((hit) => esc(hit.id)).join("、")}</span>` : ""}</span>
                </div>` : "";
            const followUp = appointment.followUp ? `
                <div class="note note-warn">
                    ${ICON.info}
                    <span><strong>复诊建议：</strong>${esc(appointment.followUp.advice || "")}</span>
                </div>` : "";
            let actions = "";
            if (state.role === "DOCTOR" && appointment.status === "CHECKED_IN") {
                actions = `<button type="button" class="btn btn-ghost btn-sm" data-advice-id="${esc(appointment.id)}">填写复诊建议</button>`;
            }
            if (state.role === "NURSE" && appointment.canCheckin) {
                actions = `<button type="button" class="btn btn-sm" data-checkin-id="${esc(appointment.id)}">现场签到</button>`;
            }
            return `<div class="appt">
                <div class="appt__head">
                    <div>
                        <div class="appt__title">${esc(appointment.date)} ${esc(appointment.periodLabel)} · ${esc(appointment.deptName)} · ${esc(appointment.doctorName)}</div>
                        <div class="appt__meta">单号 ${appointment.id} · 患者 ${esc(appointment.visitorName)} · 手机 ${esc(appointment.visitorPhoneMasked)} · 序号 ${esc(appointment.seqNo)} ${appointment.queueNo ? `· 候诊号 ${appointment.queueNo}` : ""} · 来源 ${esc(SOURCE_LABEL[appointment.source] || appointment.source)}</div>
                    </div>
                    ${statusTag(appointment.status)}
                </div>
                ${triage}
                ${followUp}
                ${actions ? `<div class="appt__actions">${actions}</div>` : ""}
            </div>`;
        }).join("");
    }

    function fillReportVisitors() {
        const select = $("#staffReportVisitor");
        const previous = select.value;
        const seen = new Map();
        state.appointments.forEach((appointment) => {
            if (appointment.status === "CHECKED_IN" && !seen.has(appointment.visitorId)) {
                seen.set(appointment.visitorId, appointment.visitorName);
            }
        });
        select.innerHTML = Array.from(seen.entries())
            .map(([id, name]) => `<option value="${esc(id)}">${esc(name)} · ${id}</option>`).join("");
        if (seen.has(Number(previous))) select.value = previous;
    }

    const loadReports = portal.withRetry("#staffReportList", fetchReports);

    async function fetchReports() {
        const container = $("#staffReportList");
        if (state.role !== "DOCTOR") {
            container.innerHTML = emptyState("当前角色无权查看报告内容");
            return;
        }
        $("#staffReportDetailCard").hidden = true;
        state.selectedReport = null;
        if (!state.appointments.length) await loadAppointments();
        const visitorId = $("#staffReportVisitor").value;
        if (!visitorId) {
            container.innerHTML = emptyState("暂无可查看的患者");
            return;
        }
        container.innerHTML = skeleton(2);
        const reports = await api(`/api/reports?visitorId=${encodeURIComponent(visitorId)}`);
        if (visitorId !== $("#staffReportVisitor").value) return;
        if (!reports.length) {
            container.innerHTML = emptyState("该患者暂无已发布报告");
            return;
        }
        container.innerHTML = reports.map((report) => `
            <button type="button" class="report-card" data-staff-report-id="${esc(report.id)}">
                <span class="avatar ${report.abnormalFlag ? "" : "avatar-ok"}">${ICON.doc}</span>
                <span class="report-card__body">
                    <span class="report-card__title">${esc(report.type)}
                        ${report.abnormalFlag ? '<span class="tag tag-danger">有异常项</span>' : '<span class="tag tag-ok">未见异常</span>'}
                    </span>
                    <span class="report-card__meta">${esc(formatDateTime(report.publishedAt))} · 解读${report.readingAvailable ? "可查看" : "暂不可用"}</span>
                </span>
                ${ICON.chevron}
            </button>
        `).join("");
    }

    async function loadReportDetail(id) {
        state.selectedReport = id;
        $("#staffReportDetailCard").hidden = true;
        const [detail, reading] = await Promise.all([
            api(`/api/reports/${id}`),
            api(`/api/reports/${id}/reading`),
        ]);
        if (state.selectedReport !== id) return;
        $("#staffReportDetailCard").hidden = false;
        const items = detail.items || [];
        const abnormalCount = items.filter((item) => item.abnormal).length;
        const summary = !items.length ? '<div class="note note-warn">项目数据暂不可用，请核对原始报告。</div>'
            : items.some(item => item.needsReview) ? '<div class="note note-warn">部分结果与参考范围标记不一致，请联系医师核对。</div>'
            : abnormalCount
            ? `<div class="abnormal-summary">${ICON.alert}<span>共 ${items.length} 项，其中 ${abnormalCount} 项超出参考范围</span></div>`
            : `<div class="note" style="margin-bottom: var(--sp-3);"><span>共 ${items.length} 项，均在参考范围内</span></div>`;
        const rows = items.map((item) => `
            <tr>
                <td>${esc(item.name)}</td>
                <td><span class="result-value ${item.abnormal ? "is-abnormal" : ""}">${esc(item.value)} ${esc(item.unit || "")}</span></td>
                <td class="muted">${esc(item.referenceRange || "—")}</td>
                <td>${item.abnormal
                    ? `<span class="tag tag-danger">异常 · ${esc(item.abnormalText || "超出参考范围")}</span>`
                    : item.needsReview ? '<span class="tag tag-warn">待核对</span>' : '<span class="tag tag-ok">正常</span>' }</td>
            </tr>`).join("");
        $("#staffReportDetail").innerHTML = `
            <h3 class="section-title">${esc(detail.type)} · ${esc(formatDateTime(detail.publishedAt))}</h3>
            ${detail.criticalAlert ? `<div class="note note-danger">${esc(detail.criticalAlert)}</div>` : ""}
            ${summary}
            <div class="table-wrap"><table>
                <thead><tr><th>项目</th><th>结果</th><th>参考区间</th><th>提示</th></tr></thead>
                <tbody>${rows}</tbody>
            </table></div>
            <p class="small" style="margin-top: var(--sp-3);"><strong>结论：</strong>${esc(detail.conclusion || "")}</p>
            <div class="reading" style="margin-top: var(--sp-3);">
                <strong>通俗解读 · 请以医师诊断为准</strong>
                ${reading.available
                    ? `<p>${esc(reading.summary || "")}</p><p>${esc(reading.abnormalNotes || "")}</p>`
                    : `<p>${esc(reading.message || "解读暂不可用")}</p>`}
            </div>
        `;
    }

    function openAdvice(id) {
        const appointment = state.appointments.find((item) => Number(item.id) === Number(id));
        if (!appointment) return;
        state.adviceAppointment = appointment;
        $("#advicePatient").textContent = `${appointment.visitorName} · ${appointment.date} ${appointment.periodLabel} · ${appointment.deptName}`;
        $("#adviceText").value = "";
        $("#adviceHint").value = "";
        $("#adviceDialog").showModal();
    }

    async function submitAdvice() {
        if (!state.adviceAppointment) return;
        const advice = $("#adviceText").value.trim();
        if (!advice) {
            toast("请填写复诊建议", true);
            return;
        }
        await api("/api/follow-ups", {
            method: "POST",
            body: {
                appointmentId: state.adviceAppointment.id,
                advice,
                nextVisitHint: $("#adviceHint").value.trim(),
            },
        });
        $("#adviceDialog").close();
        toast("复诊建议已保存，患者可在预约记录中看到");
        await loadAppointments();
    }

    async function nurseCheckin(id) {
        const data = await api(`/api/appointments/${id}/checkin`, {
            method: "POST",
            body: {channel: "COUNTER"},
        });
        toast(`现场签到成功，候诊序号 ${data.queueNo}`);
        await loadAppointments();
    }

    const loadStats = portal.withRetry("#staffStats", fetchStats);

    async function fetchStats() {
        const container = $("#staffStats");
        container.innerHTML = skeleton(2);
        const from = $("#statsFrom").value;
        const to = $("#statsTo").value;
        if (from && to && from > to) {
            container.innerHTML = emptyState("开始日期不能晚于结束日期，请重新选择");
            return;
        }
        const query = [];
        if (from) query.push(`from=${encodeURIComponent(from)}`);
        if (to) query.push(`to=${encodeURIComponent(to)}`);
        const data = await api(`/api/stats/appointments${query.length ? `?${query.join("&")}` : ""}`);
        if (!data.byDepartment.length) {
            container.innerHTML = emptyState("所选日期范围内暂无排班");
            return;
        }
        const percent = (value) => `${(value * 100).toFixed(1)}%`;
        const table = (rows, title) => {
            if (!rows || !rows.length) return "";
            return `<h3 class="section-title">${esc(title)}</h3>
            <div class="table-wrap"><table>
                <thead><tr><th>维度</th><th class="num">号源总量</th><th class="num">已约</th><th class="num">预约数</th><th class="num">已签到</th><th class="num">已取消</th><th class="num">爽约</th><th class="num">使用率</th><th class="num">爽约率</th></tr></thead>
                <tbody>${rows.map((row) => `
                    <tr><td class="cell-strong">${esc(row.label)}</td>
                    <td class="num">${esc(row.quota)}</td><td class="num">${esc(row.booked)}</td>
                    <td class="num">${esc(row.appointments)}</td><td class="num">${esc(row.checkedIn)}</td><td class="num">${esc(row.cancelled)}</td>
                    <td class="num">${esc(row.missed)}</td><td class="num">${percent(row.usageRate)}</td>
                    <td class="num">${row.checkedIn + row.missed ? percent(row.noShowRate) : "—"}</td></tr>`).join("")}</tbody>
            </table></div>`;
        };
        container.innerHTML = `
            <div class="kpis">
                <div class="kpi"><div class="kpi__label">号源总量</div><div class="kpi__value">${esc(data.totalQuota)}</div></div>
                <div class="kpi"><div class="kpi__label">已约号源</div><div class="kpi__value">${esc(data.totalBooked)}</div></div>
                <div class="kpi"><div class="kpi__label">预约单数</div><div class="kpi__value">${esc(data.totalAppointments)}</div></div>
                <div class="kpi kpi--ok"><div class="kpi__label">号源使用率</div><div class="kpi__value">${percent(data.usageRate)}</div></div>
                <div class="kpi kpi--warn"><div class="kpi__label">爽约率</div><div class="kpi__value">${data.checkedIn + data.missed ? percent(data.noShowRate) : "—"}</div></div>
                <div class="kpi"><div class="kpi__label">爽约数</div><div class="kpi__value">${esc(data.missed)}</div></div>
            </div>
            <p class="small muted">${esc(data.from)} 至 ${esc(data.to)} · 号源使用率按已约占总量计算。爽约率 = 爽约数 ÷（已签到数 + 爽约数），无到诊结果时显示“—”。</p>
            ${table(data.byDepartment, "按科室")}
            ${table(data.byPeriod, "按时段")}
            ${table(data.byDoctor, "按医师")}
        `;
    }

    function bind() {
        $$(".side__nav button").forEach((button) => {
            button.addEventListener("click", () => activateTab(button.dataset.tab));
        });
        $("#loadSchedulesBtn").addEventListener("click", () => {
            $("#scheduleFeedback").textContent = "";
            loadSchedules().catch(handleError);
        });
        $("#refreshStaffAppointments").addEventListener("click", () => loadAppointments().catch(handleError));
        $("#loadStaffReports").addEventListener("click", () => loadReports().catch(handleError));
        $("#staffReportVisitor").addEventListener("change", () => loadReports().catch(handleError));
        $("#loadStatsBtn").addEventListener("click", () => loadStats().catch(handleError));
        $("#submitAdvice").addEventListener("click", async event => {
            const button = event.currentTarget;
            button.disabled = true;
            try {
                await submitAdvice();
            } catch (error) {
                handleError(error);
            } finally {
                button.disabled = false;
            }
        });
        $$("[data-close-dialog]").forEach((button) => {
            button.addEventListener("click", () => {
                const dialog = document.getElementById(button.dataset.closeDialog);
                if (dialog) dialog.close();
            });
        });
        $("#patientSearch").addEventListener("input", renderPatients);
        $("#patientStatus").addEventListener("change", renderPatients);
        $("#quotaForm").addEventListener("submit", async event => {
            event.preventDefault();
            event.submitter.disabled = true;
            try {
                await updateSlot(event.currentTarget.dataset.id, {quota: $("#quotaInput").valueAsNumber});
            } catch (error) {
                handleError(error);
            } finally {
                event.submitter.disabled = false;
            }
        });
        $("#staffScheduleList").addEventListener("click", (event) => {
            const edit = event.target.closest("[data-quota]");
            if (edit) editQuota(edit.dataset.quota);
            const reopen = event.target.closest("[data-reopen]");
            if (reopen && window.confirm("恢复该时段挂号？此前取消的预约不会自动恢复。")) {
                updateSlot(reopen.dataset.reopen, {status: "OPEN"}).catch(handleError);
            }
            const button = event.target.closest("[data-suspend-id]");
            if (button) suspendSchedule(button.dataset.suspendId).catch(handleError);
        });
        $("#staffAppointmentList").addEventListener("click", (event) => {
            const advice = event.target.closest("[data-advice-id]");
            if (advice) openAdvice(advice.dataset.adviceId);
            const checkin = event.target.closest("[data-checkin-id]");
            if (checkin) nurseCheckin(checkin.dataset.checkinId).catch(handleError);
        });
        $("#staffReportList").addEventListener("click", (event) => {
            const button = event.target.closest("[data-staff-report-id]");
            if (button) loadReportDetail(button.dataset.staffReportId).catch(handleError);
        });
    }

    async function init(account, label) {
        state.role = account.role;
        bind();
        $("#staffDate").value = todayString();
        $("#statsFrom").value = todayString(-29);
        $("#statsTo").value = todayString();
        try {
            $("#accountName").textContent = label + " · " + account.userId;
            if (state.role === "DOCTOR") {
                const doctor = (await api("/api/doctors")).find(item => item.id === account.userId);
                if (doctor) $("#accountName").textContent = doctor.name + " · " + label;
            }
            await loadDepartments();
            applyRole();
            activateTab(allowedTabs()[0]);
        } catch (error) {
            handleError(error);
        }
    }

    portal.start(init);
})();
