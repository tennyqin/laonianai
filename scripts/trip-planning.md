# 行程规划与留存验证

英文与中文页面共用收藏和出发清单。首次访问时首页不显示回访卡片。手动保存的攻略、城市、景点、路线、行程日期、酒店和清单存在本浏览器的 `cvm:trip:v1` 中。用户可打开页头的书签清空。设备间不会同步，共用电脑上用完应清空。日期是旅行计划，任何收藏都不表示已经获准入境。

从日期工具或路线详情点击继续核验，同一标签页暂存必要的日期、前后站及口岸。目标地址必须完全匹配，读取即清除，超过 15 分钟不采用。未保存护照有效性确认、客票确认或历史停留明细。新标签页和存储受限的浏览器应允许手动填写。分享功能沿用公开规范网址。

## 本地检查

- 运行 `mvn test` 检查双语渲染、政策和内链，再运行 `node --test scripts/check-analytics.cjs`。
- 启动应用时使用 `--analytics.enabled=false`。Playwright 环境可运行 `node scripts/check-trip.cjs http://127.0.0.1:8080 edge` 和 `node scripts/check-trip.cjs http://127.0.0.1:8080 webkit`。用实际本地端口替换 8080。
- 在手机上验证保存后回访、切换语言、删除单项和清空。确认转机剩余时间不会被解释为临时入境许可。测试过程中不应向真实社交平台发送内容。

## GA4 上线后核验

在 DebugView 用自有测试会话走一遍下面的路径。抓取事件参数时使用测试数据。自定义事件只传动作、公开页面标识等允许字段。禁止将日期、酒店内容、行程表单、分享正文及完整查询字符串加入事件。自定义维度建议按事件范围注册 `measurement_version`、`page_kind`、`entry_page_kind`、`content_id`、`city_slug`、`route`、`action`、`share_source`、`result_status`。以版本 `20261226_trip` 的自定义事件和正式上线时间区分新旧流量。

| 目标 | 验证方法 |
| --- | --- |
| 查询完成 | 按会话看 checker_start 到 checker_screening_complete。日期工具看 date_calculation_start 到 date_calculation_complete。跨城工具看 city_trip_start 到 city_trip_complete。核验完成不代表准入 |
| 查询后继续规划 | 在看到 checker_result 或 date_calculation_result 的会话中，看之后发生 result_city_open、result_route_open 或 next_step_click 的会话占比。先分开看三类，再对会话去重 |
| 城市有效互动 | 城市着陆会话的 city_interaction、city_duration_select、city_copy_place 和 city_trip_complete。前者每次可见页面仅记录一次浏览器输入，不足以区分真人与自动访问 |
| 有效收藏 | trip_save 的 action 限定 city、place、route、article、itinerary。notes、task_done 和 task_undo 分开看。除以看过相应功能的会话数 |
| 回访 | 以首次有效收藏用户为群组，观察后续 7 天开启新会话并触发 trip_open 且 action 为 resume 的用户。与 GA4 全站第 7 天回访分开呈现 |
| 分享 | 按 share_source 统计 share_select 与 share_copy 的会话数。文章底部直达平台或复制会跳过 share_open。选择平台不等于实际发布 |

建议将 checker_screening_complete 和有效收藏设为关键事件。若用 GA4 创建基于 trip_save 的收藏事件，需限制 action，避免将编辑酒店和撤销勾选计为新增收藏。先核对后台现有配置，避免与 checker_complete 或 city_trip_complete 重复计算。

## 排查城市访问异常

1. 用同一时区和相同完整日期区间，分开比较 Direct、Organic Search 与引荐渠道，再按设备、城市着陆页和语言拆分。GA4 会话、互动秒数及 Search Console 点击的定义不同。
2. 若多个城市在相同时段出现数量接近且零互动的会话，用 CDN 或服务器按小时汇总的访问量、客户端类别和页面请求顺序交叉验证。保留原始报表，未查明前不剔除 Direct。
3. 如存在可复现的真人访问但没有互动事件，检查发布版本、脚本响应、标签执行、同意设置、浏览器拦截和 GA4 数据过滤器。用 DebugView 核对相同操作是否重复触发。
4. 上线后至少保留一个完整周的基线，等回访群组观察期成熟再比较。优先看任务完成和后续规划，同步报告样本数与每次会话平均互动时长。

## 分享入口

按事件范围的 share_source 区分 header（页头）、city_title（城市）、route_title（路线）、article_end（文章末尾）、mobile_bar（手机操作栏）、policy_summary（政策摘要）、checker_result（入境核验）、date_result（日期）和 route_result（跨城）。share_select 的 action 标记平台，share_copy 只在写入剪贴板成功后记录。同一页面的不同入口可比较使用量，曝光率不同，不能直接把使用量当作点击率。

运行 `node scripts/check-sharing.cjs http://127.0.0.1:8080 edge` 或将 edge 改成 webkit。测试拦截外部导航，模拟系统分享与剪贴板，不向第三方发送内容。
