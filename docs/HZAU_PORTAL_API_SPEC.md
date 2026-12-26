# 华中农业大学门户开放接口与插件扩展清单

本文档记录通过华农统一信息门户（`https://portal-paas.hzau.edu.cn/main.html`）实测盘点出的校内二级服务与接口规范，可直接配合 [AI_PLUGIN_SPEC.md](./AI_PLUGIN_SPEC.md) 生成标准 `.osplugin` 插件。

> 安全说明：本文档仅记录公开接口路径、参数结构与鉴权方式，**不含任何账号密码、Cookie、TGC、Token 或仓库密钥**。

---

## 一、统一身份认证（CAS SSO）与门户聚合接口

- **认证中心**：`https://cas-paas.hzau.edu.cn/cas/login?service=<urlencoded_target>`
- **宿主共享凭据**：插件通过 `PluginHost.getString(...)` 读取设置页统一认证状态（`campus.username`、`campus.password`、`campus.cas_tgc`），通过 `HzauCasSession.loginOrRestore(u, p, tgc)` 免密直通各 CAS 子系统。
- **门户聚合接口**（`portal-service.hzau.edu.cn` / `formflow.hzau.edu.cn`）：
  - 全部服务目录：`POST https://portal-service.hzau.edu.cn/v2/service/serviceShowAll?keyWord=&showPublic=true&returnType=label&showType=8aaa85387a3c9408017a3cd911c30037&my=false&serviceType=1,2,3,4`
  - 校园卡余额：`GET https://portal-service.hzau.edu.cn/v2/personalData/getMyECard`
  - 水电费概览：`GET https://portal-service.hzau.edu.cn/portalCenter/v2/personalData/getWaterElectric`
  - 图书借阅概要：`GET https://portal-service.hzau.edu.cn/v2/personalData/getMyBooks`
  - 待办事务计数：`GET https://formflow.hzau.edu.cn/ttc/v1/count/ttcCount`

---

## 二、图书馆预约系统（已接入 `hzau.library v2.3.1`）

### 2.1 座位预约系统（`libseat.hzau.edu.cn`）
- **CAS SSO 入口**：`https://cas-paas.hzau.edu.cn/cas/login?service=http%3A%2F%2Flibseat.hzau.edu.cn%2Fcas`
- **认证方式**：CAS SSO 跳转至 `/cas?ticket=...` 后写入 `JSESSIONID` Cookie（随后的 `/;jsessionid=...` 跳转可能返回 400，但 Cookie 已生效，可直接携带 Cookie 访问业务接口）。
- **实测路由与只读接口**：
  - 查询实时空座：`GET http://libseat.hzau.edu.cn/freeBook/ajaxSearch?onDate=YYYY-MM-DD&building=null&room=null&hour=null&startMin=null&endMin=null&power=null&window=null`（返回 JSON，`seatStr` 字段包含 `<li id="seat_<id>">` 空座列表）
  - 自选座位页：`GET http://libseat.hzau.edu.cn/self`
  - 布局选座页：`GET http://libseat.hzau.edu.cn/map`
  - 常用座位：`GET http://libseat.hzau.edu.cn/freeBook/fav`
  - 我的预约（近 30 天）：`GET http://libseat.hzau.edu.cn/history?type=SEAT`
  - 违约记录（近 60 天）：`GET http://libseat.hzau.edu.cn/user/violations`
- **预约规则摘要**：当日 06:00–23:00 可约，次日 22:00–23:00 开放；单日最多 3 次，单次 0.5–15 小时；开场前 ≥15 分钟可取消，开场 30 分钟内需刷卡/扫码签到；暂离保留 30 分钟（11:00–13:00 与 17:00–19:00 保留 90 分钟）。

### 2.2 图书馆信息空间 / 研讨间预约（`libroom.hzau.edu.cn`）
- **CAS SSO 入口**：`https://cas-paas.hzau.edu.cn/cas/login?service=http%3A%2F%2Flibroom.hzau.edu.cn%2Floginall.aspx%3Fpage%3Dcenter`
- **认证方式**：CAS SSO 跳转建立 ASP.NET Session Cookie（Cookie 绑定在 `libroom.hzau.edu.cn` 域名，后续 AJAX 请求必须同域访问，不可改用 IP `218.199.76.10`）。
- **空间分类（共 9 类，已实测 `kind_id`）**：
  - 小组研究室（`kind_id=100455313`，如立春 A611、雨水 A612 等）
  - 学术讨论间（`kind_id=100455315`）
  - 影音鉴赏间（`kind_id=100455317`）
  - 数字悦读空间-研讨区（`kind_id=101391976`）
  - 课程学习专用（`kind_id=103299473`）
  - 求职面试专用（`kind_id=107874291`）
  - 数字阅览区（`101383878`）、音乐鉴赏区（`101391972`）、新技术体验区（`101391974`）
- **实测只读接口**：
  - 指定日期各房间预约占用状态：`GET http://libroom.hzau.edu.cn/ClientWeb/pro/ajax/device.aspx?dev_order=&kind_order=&classkind=1&display=cld&md=d&kind_id=<kindId>&purpose=&selectOpenAty=&cld_name=default&date=YYYYMMDD&act=get_rsv_sta`
  - 个人空间预约记录：`GET http://libroom.hzau.edu.cn/ClientWeb/pro/ajax/center.aspx?act=get_History_resv&strat=90&StatFlag=New`（JSON `msg` 字段返回 HTML `<tbody><tr>...</tr></tbody>`）

### 2.3 图书借阅系统（OPAC）
- **入口**：`http://218.199.76.7:8991/F`（Ex Libris Aleph，经 CAS `pds_handle` 登录，含我的借阅、电子书架、读者荐购）。

---

## 三、宿舍报修 / 校园维修（已接入 `hzau.affairs v2.3.0`）

- **移动端 Web 入口**：`https://bx.hzau.edu.cn/wxweb/`
- **CAS SSO 换票入口**：`https://cas-paas.hzau.edu.cn/cas/login?service=https%3A%2F%2Fbx.hzau.edu.cn%2FappcasRepaire%2Fsso%2Flogin.jsp`（前端亦可走 `POST https://bx.hzau.edu.cn/appsys/sso/exchange`）
- **实测接口清单**：
  - 当前用户信息：`GET https://bx.hzau.edu.cn/appsys/sys/user/info`
  - 微信端菜单：`POST https://bx.hzau.edu.cn/appsys/sys/wxmeun/meun_list`
  - 上次报修表单预填：`GET https://bx.hzau.edu.cn/appor/repairmanage/applicationManage/queryLastForm?applicantId=<学号>`
  - 校区/园区字典：`POST https://bx.hzau.edu.cn/appor/baseset/campus/getCampus?t=<ts>&type=houqin`
  - 楼栋字典：`POST https://bx.hzau.edu.cn/appor/baseset/building/getBuilding?campusId=<campusId>`
  - 故障事项分组：`POST https://bx.hzau.edu.cn/appor/baseset/maintenanceItemGroup/getMaintenanceItemGroup`
  - 我的报修单列表：`POST https://bx.hzau.edu.cn/appor/wx/repair/list?t=<ts>&applicantId=<学号>&queryMyRepair=1&page=1&size=15`
- **我要报修核心表单字段**：报修人（学号、姓名、联系方式）、故障地点（报修单位如 `荟园学生宿舍`、楼栋、详细房间号）、故障内容（事项分组、具体事项、报修描述、图片/媒体附件）。

---

## 四、华农门户其余可插件化高价值服务清单

门户「服务大厅」共 8 大域 76 项服务，除已实现的课表、成绩、考试、南湖跑、健康云、电费、网费、校巴、充电桩、智慧场馆、空教室、校历、图书馆预约、学工请假、宿舍报修外，以下服务均走 CAS SSO，适合继续模块化做成独立插件：

| 候选插件 / 功能 | 入口地址 | 鉴权方式 | 典型能力 |
| --- | --- | --- | --- |
| 公寓服务与选房 | `https://gyxc.hzau.edu.cn/homedl/sso-client/index` | CAS SSO | 入住、调宿、退宿、公寓信息查询 |
| 团委活动场地预约 | `http://211.69.132.92/booking/booking/index` | CAS SSO | 学生活动室/会议场地查询与预约 |
| 校园网在线管理 | `https://zizhu.hzau.edu.cn/home` | CAS SSO | 查看在线终端、一键下线、套餐与流量明细 |
| 门户一卡通与待办 | `https://portal-service.hzau.edu.cn/v2/personalData/getMyECard` | CAS SSO | 校园卡余额、待办事宜计数、借阅概览 |
| e建安系统 | `https://ejan.hzau.edu.cn/Home` | CAS SSO | 我的车辆、报修、用能、服务业务 |
| 网上办事大厅 | `https://ehall.hzau.edu.cn/oauth/succ?redirect=%2Fdashboard&authmode=cas` | CAS SSO | 全校高频线上流程办理与进度跟踪 |
| 教育教学在线 / 狮山智学 | `https://jyjx.hzau.edu.cn/personal-center` | CAS SSO | 课程公告、作业截止提醒 |
| 校园地图 | `http://gis.hzau.edu.cn/index.shtml` | 公开 | 校内建筑与设施检索 |
| 西苑速购 / 智慧食安 | `https://shop.hzau.edu.cn/`、`https://zhsa.hzau.edu.cn/Easy7/#/` | 公开 | 校园云仓商品、食堂后厨与食安公示 |

---

## 五、企业微信（华中农大微校园）接口采集与脱敏分享指南

企业微信工作台里的应用通常分为 **H5 网页应用**（最常见，如电费充值、缴费大厅、校医院预约、心理预约、部分报修）和 **微信小程序**。要让我分析并接入里面的新接口，按以下任意一种方式采集并脱敏后发给我即可：

### 方法 1：PC 端企业微信 + 浏览器导出 HAR（最简单，推荐 H5 应用）
1. 在电脑端登录「企业微信」→ 打开「工作台」→ 点击目标应用。
2. 点击右上角 `···` → 选择 **「复制链接」** 或 **「用默认浏览器打开」**（如果页面支持普通浏览器打开，或把链接发给我即可）。
3. 在 Chrome / Edge 打开后按 `F12` → 切到 **Network（网络）** → 勾选 `Preserve log` → 筛选 `Fetch/XHR` → 操作一遍查询/列表页面（不要提交支付或真实工单）。
4. 右键任意请求 → **Save all as HAR with content**（导出 `.har` 文件），或者右键具体 API 请求选 **Copy as cURL (bash)**。

### 方法 2：PC 端 / 手机端 Reqable 抓包（通用，支持企微内置 WebView 与小程序）
1. 安装开源/免费的 **Reqable**（Windows / Android 均支持）。
2. 开启 HTTPS 代理并按向导信任本机根证书（Android 如无 Root 可优先在 **PC 端企业微信** 中打开工作台应用，PC 端抓包无需 Root，成功率最高）。
3. 在 Reqable 中按域名过滤（例如 `*.hzau.edu.cn`），点开目标企微应用浏览各个只读页面。
4. 选中目标 API 请求，右键导出 **HAR / JSON / cURL**。

### 发给 AI 前的 3 步脱敏（非常重要）
把抓到的 HAR、cURL 或 JSON 发给我之前，只需把以下敏感值替换成 `REDACTED`（保留字段名和数据结构即可）：
- `Cookie`、`Authorization`、`token`、`TGC`、`JSESSIONID`
- 个人手机号、身份证号、银行卡号、支付订单号
- 密码字段

只要保留 **请求 URL、HTTP Method、Query/Body 字段结构、响应 JSON 结构**，我就能直接补齐到本文档，并按规范做成原生液态玻璃插件！
