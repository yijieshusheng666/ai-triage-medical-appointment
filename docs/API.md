# 接口文档（第一版）

## 1. 通用约定

### 1.1 统一响应

```json
{ "code": 0, "message": "ok", "data": {} }
```

- `code=0` 表示成功；非 0 时 `message` 为可读错误原因，HTTP 状态码同步表达错误类型。
- 常见状态码：400 参数错误、401 未登录或会话失效、403 越权、404 不存在、409 业务冲突（约满、状态不允许、急诊需二次确认、报告未发布）、503 号源实时校验不可用、500 系统异常。

### 1.2 会话登录

`POST /api/session` 接收 JSON。账号和访问码见运行目录 `keys/accounts.properties`。以下示例中的占位符需替换为本机值。

```http
POST /api/session
Content-Type: application/json
X-Requested-With: triage

{"role":"PATIENT","userId":1,"code":"<本机访问码>"}
```

登录后保存响应中的 `TRIAGE_SESSION` Cookie。`GET /api/session` 返回当前身份，`DELETE /api/session` 退出。所有非 GET、HEAD 请求都需带 `X-Requested-With: triage`。前端追加 `X-Account: PATIENT:1` 校验当前页面与会话是否一致，防止跨标签页误操作。角色和用户编号只取自服务端会话。科室树、医师和公开号源可匿名查询。下文示例省略公共请求头。

### 1.3 幂等

`POST /api/appointments` 必须携带请求头：

```http
Idempotency-Key: <客户端生成的唯一键>
```

幂等键最长 128 个字符，复诊挂号也需要提交。重试同一有效预约返回原单。就诊人、号源、导诊会话或复诊类型不同，以及原预约已取消，均返回 409。同一就诊人不能重复占用同一号源。

## 2. 接口清单

| 方法 | 路径 | 说明 | 权限 | 来源 |
|---|---|---|---|---|
| POST | `/api/triage/sessions` | 创建导诊会话并提交首句描述 | 患者/分诊台 | 文档表 6-2 |
| POST | `/api/triage/sessions/{id}/answer` | 回答追问 | 会话所有者/分诊台 | 文档表 6-2 |
| GET | `/api/triage/sessions/{id}/result` | 获取科室推荐与紧迫度 | 会话所有者/分诊台 | 文档表 6-2 |
| GET | `/api/departments/tree` | 科室树 | 公开 | 文档表 6-2 |
| GET | `/api/doctors` | 按科室查询医师 | 公开 | 文档表 6-2 |
| GET | `/api/schedules` | 查询号源 | 公开 | 文档表 6-2 |
| POST | `/api/appointments` | 提交预约（幂等） | 患者本人/分诊台代约 | 文档表 6-2 |
| PUT | `/api/appointments/{id}/reschedule` | 改约 | 患者本人/分诊台/门诊管理 | 文档表 6-2 |
| DELETE | `/api/appointments/{id}` | 退号 | 患者本人/分诊台/门诊管理 | 文档表 6-2 |
| POST | `/api/appointments/{id}/checkin` | 签到 | 患者本人/分诊台 | 文档表 6-2 |
| GET | `/api/reports?visitorId=` | 报告列表 | 就诊人授权 | 文档表 6-2 |
| GET | `/api/reports/{id}` | 报告详情 | 就诊人授权 | 文档表 6-2 |
| GET | `/api/reports/{id}/reading` | 报告通俗解读 | 就诊人授权 | 文档表 6-2 |
| POST | `/api/follow-ups` | 复诊建议与预约 | 医师/患者/分诊台 | 文档表 6-2 |
| POST | `/api/visitors` | 绑就诊人（实名校验） | 患者 | 文档表 6-2 |
| GET | `/api/doctor/schedules` | 医师查询本人排班 | 医师 | 文档表 6-2 |
| PUT | `/api/schedules/{id}` | 停诊或调整号源 | 门诊管理 | 文档表 6-2 |
| GET | `/api/stats/appointments` | 预约统计 | 门诊管理/医师本人/分诊台/系统管理 | 文档表 6-2 |
| GET | `/api/appointments` | 预约列表 | 患者本人/医师本人接诊/分诊台/门诊管理 | **补充** |
| GET | `/api/visitors` | 本人就诊人列表 | 患者 | **补充** |

补充说明：文档表 6-2 为“主要接口”，未列出预约列表与就诊人列表，但“我的预约”、医师预约患者列表、分诊台查询、预约选择就诊人均依赖这两个只读能力，故补充；权限按表 2-2 角色矩阵执行。

## 3. 导诊接口

### 3.1 创建会话

```http
POST /api/triage/sessions
Content-Type: application/json
X-Requested-With: triage

{ "visitorId": 1, "chiefComplaint": "这两天胸口闷，爬楼特别喘" }
```

响应（仍需追问）：

```json
{
  "code": 0, "message": "ok",
  "data": {
    "sessionId": 1,
    "status": "CLARIFYING",
    "questions": [
      { "field": "accompanying", "text": "有没有伴随其他症状？……" },
      { "field": "nature", "text": "这种不适是什么感觉？……" }
    ]
  }
}
```

急诊规则命中时直接返回结果（`status=EMERGENCY`，`questions=[]`）。

### 3.2 回答追问

```http
POST /api/triage/sessions/1/answer

{ "field": "accompanying", "answer": "没有出冷汗，就是有点恶心" }
```

`field` 取上一条追问的字段；可缺省，缺省时仅做自由文本抽取。总追问轮次最多 5 轮，达到上限仍未齐备时按现有要素给出规则兜底建议。

### 3.3 结果

```http
GET /api/triage/sessions/1/result
```

```json
{
  "code": 0, "message": "ok",
  "data": {
    "sessionId": 1,
    "status": "EMERGENCY",
    "deptFirst": { "id": 3, "code": "CARD", "name": "心血管内科" },
    "deptAlt": [ { "id": 4, "code": "RESP", "name": "呼吸内科" } ],
    "urgency": "EMERGENCY",
    "urgencyLabel": "急诊",
    "urgencyAdvice": "立即前往急诊或拨打急救电话",
    "reason": "存在急诊指征（……），建议立即前往急诊……",
    "ruleHits": [ { "id": "ER-01", "name": "持续胸痛超过十五分钟不缓解" } ],
    "symptoms": ["CHEST_PAIN"],
    "symptomNames": ["胸痛/胸闷"],
    "disclaimer": "本建议仅供参考，请以医师诊断为准",
    "emergency": {
      "callNumber": 120,
      "address": "本院急诊科：门诊楼一层东侧（演示地址……）",
      "route": "到院后由南门进入……",
      "precautions": ["疑似心梗：保持静卧……"]
    },
    "bookingEntryVisible": false
  }
}
```

- `bookingEntryVisible=false` 时前端不展示常规预约入口，只展示急救指引与“我仍要预约门诊”次级入口。
- 强行预约时，`POST /api/appointments` 必须携带 `triageSessionId` 且 `emergencyOverrideConfirmed=true`；预约 `source=EMERGENCY_OVERRIDE`，并写入 `EMERGENCY_OVERRIDE_BOOKING` 审计。

## 4. 号源与预约

### 4.1 号源查询

```http
GET /api/schedules?deptId=3&doctorId=1&date=2026-12-06&period=AM
```

参数均可选；`date` 为 ISO 日期，`period` 为 `AM`/`PM`。响应：

```json
{
  "code": 0, "message": "ok",
  "data": {
    "items": [{
      "id": 3, "doctorId": 1, "doctorName": "张明",
      "deptId": 3, "deptName": "心血管内科",
      "date": "2026-12-06", "period": "AM", "periodLabel": "上午",
      "quota": 8, "booked": 0, "remaining": 8,
      "doctorTitle": "主任医师", "checkedIn": null, "fee": 50,
      "slots": [
        {"time": "08:30", "remaining": 2, "ended": false},
        {"time": "09:00", "remaining": 1, "ended": false},
        {"time": "09:30", "remaining": 1, "ended": false},
        {"time": "10:00", "remaining": 1, "ended": false},
        {"time": "10:30", "remaining": 1, "ended": false},
        {"time": "11:00", "remaining": 1, "ended": false},
        {"time": "11:30", "remaining": 1, "ended": false}
      ],
      "regType": "EXPERT", "regTypeLabel": "专家",
      "status": "OPEN", "location": "门诊楼3层A区", "bookable": true
    }],
    "degraded": false,
    "cachedAt": "2026-12-05T19:39:52"
  }
}
```

`degraded=true` 表示 HIS 不可用、展示缓存号源，`notice` 给出提示；提交预约仍会实时校验，校验不可用时明确失败，不超卖。

### 4.2 提交预约

```http
POST /api/appointments
Idempotency-Key: 6f1c2d3e-...
Content-Type: application/json

{
  "visitorId": 1,
  "scheduleId": 3,
  "visitTime": "09:30",
  "triageSessionId": 1,
  "emergencyOverrideConfirmed": false
}
```

`visitTime` 为可选的北京时间 `HH:mm`，取自目标班次的 `slots`。需同时满足班次 `bookable`、时段未开始且有剩余。提交时服务端在排班锁内复核，时间非法、已开始或已约满均返回 409。省略时沿用整班预约。改约后按新班次展示，原到诊时间清空。`fee` 为演示金额（元），`checkedIn` 仅向医师、门诊管理和分诊台返回计数。

响应为就诊凭证视图，包含 `visitTime` 和`id`、`date`、`period`、`deptName`、`doctorName`、`seqNo`、`location`、`status`、`source`、`triage`、`followUp`、`warning`。

可能的 409：
- `该号源已约满，请选择其他号源`
- `该症状提示急诊风险，建议立即前往急诊；如仍要预约门诊，请二次确认`
- `该号源尚未开放` / `该就诊时段已结束`

### 4.3 改约 / 退号

```http
PUT /api/appointments/1/reschedule
{ "scheduleId": 4 }
```

```http
DELETE /api/appointments/1
```

规则：就诊日期之前可自由改约/退号；就诊当日需在时段开始前（上午 08:00、下午 14:00）完成，超过时段拒绝。退号立即释放号源。改约限同科室。列表返回 `canChange`、`canCheckin`、`queueNo` 和 `suspended`，分别表示可退改、可签到、候诊号和因停诊取消。

### 4.4 签到

```http
POST /api/appointments/1/checkin
{ "channel": "ONLINE" }
```

患者仅可线上签到；分诊台可传 `COUNTER` 现场签到。仅就诊当日、时段结束前可签到；返回候诊序号 `queueNo`。

### 4.5 预约列表

```http
GET /api/appointments?date=2026-12-06&deptId=3&status=BOOKED&visitorId=1
```

- 患者：仅本人就诊人；`visitorId` 可选。
- 医师：仅本人接诊患者，附带导诊记录（主诉、科室、紧迫度、理由、规则）。
- 分诊台/门诊管理：本院预约状态，不含导诊细节与报告内容。
- 系统管理员：无权访问。

## 5. 报告

### 5.1 列表

```http
GET /api/reports?visitorId=1
```

仅返回已发布报告（`publishedAt` 非空）。未发布报告不出现在列表中；按 ID 直接访问返回 409 `报告正在处理中`，不展示部分结果。

### 5.2 详情

```http
GET /api/reports/1
```

异常项同时返回 `abnormal=true` 与 `abnormalText`（如 `↑ 偏高`），前端以颜色 + 文字双重标识。关键异常额外返回 `criticalAlert`。

### 5.3 解读

```http
GET /api/reports/1/reading
```

```json
{
  "code": 0, "message": "ok",
  "data": {
    "available": true,
    "summary": "本次生化检查共4项，其中3项超出参考范围。 请以医师诊断为准",
    "abnormalNotes": "血糖为8.6mmol/L，高于参考范围……",
    "generatedAt": "2026-12-05T19:28:12",
    "disclaimer": "请以医师诊断为准"
  }
}
```

解读未生成时返回 `available=false`、`message=解读暂不可用`，报告原文仍可查看。

医师仅可访问已有本人签到接诊记录的就诊人报告。`needsReview=true` 提示原始数值与标记需要核对，此时保留原值并暂停自动解读。

## 6. 复诊

```http
POST /api/follow-ups
```

医师填写建议：

```json
{ "appointmentId": 1, "advice": "建议两周后复查……", "nextVisitHint": "两周内" }
```

患者或分诊台发起复诊预约时需携带 `Idempotency-Key`。

```json
{ "appointmentId": 1, "scheduleId": 3 }
```

`appointmentId` 为原就诊预约，原预约须为已签到/已完成就诊状态；目标号源须与原预约同科室。返回 `advice` 与新的 `appointment`，新预约 `source=FOLLOW_UP`。未完成就诊的原预约返回 409。

## 7. 就诊人

```http
GET /api/visitors
```

```http
POST /api/visitors
{ "name": "李秀英", "idCard": "110101199203150024", "phone": "13900139000", "relation": "SPOUSE" }
```

三要素校验（姓名、证件号校验位、手机号格式）；一个账号最多 5 名就诊人；证件号重复绑定返回 409；校验失败提示“请至线下窗口办理”。

## 8. 排班、停诊与统计

### 8.1 医师本人排班

```http
GET /api/doctor/schedules?from=2026-12-05&to=2026-12-18
```

仅医师角色；返回本人全部状态排班。

### 8.2 停诊/调整号源

```http
PUT /api/schedules/4
X-Requested-With: triage

{ "status": "SUSPENDED" }
```

或调整数量：

```json
{ "quota": 12 }
```

停诊响应包含 `affected`（已约患者与通知状态）和 `alternatives`（同科室其他医师或顺延时段）。调量范围为 0 到 10000，不能低于已约数。已结束时段不可改动。传 `{"status":"OPEN"}` 可恢复后续挂号，原取消记录保留。停诊导致的取消 `status=CANCELLED`，不计爽约。

### 8.3 统计

```http
GET /api/stats/appointments?from=2026-11-06&to=2026-12-05
```

返回总号源、已约、预约单数、签到/取消/爽约、使用率、爽约率，以及按科室、时段、医师三个维度的明细。医师角色仅统计本人排班。爽约率按爽约数除以签到与爽约之和，分母为零时接口返回 0，页面显示“—”。

## 9. 枚举

- 紧迫度：`EMERGENCY` / `URGENT` / `NORMAL`
- 会话状态：`TRIAGING` / `CLARIFYING` / `ADVISED` / `EMERGENCY`
- 预约状态：`BOOKED` / `CHECKED_IN` / `CANCELLED` / `MISSED`
- 预约来源：`ONLINE` / `TRIAGE` / `COUNTER` / `FOLLOW_UP` / `EMERGENCY_OVERRIDE`
- 号源状态：`OPEN` / `SUSPENDED` / `CLOSED`
- 号别：`NORMAL` / `EXPERT` / `SPECIAL`
- 时段：`AM` / `PM`

## 10. 错误与降级

| 场景 | 行为 |
|---|---|
| 号源并发 | 原子更新失败返回 409，仅一单成功 |
| HIS 连续失败 | 10 次后熔断 5 分钟；查询走缓存并标注，预约提交明确失败 |
| 模型不可用 | 导诊按规则给出科室与急诊判断，提示“智能追问不可用” |
| 报告解读失败 | 报告原文可查，解读区显示“解读暂不可用” |
| 报告未发布 | 409“报告正在处理中”，不返回部分结果 |
| 跨就诊人访问 | 403，并写入 `REPORT_ACCESS_DENIED` 审计 |
