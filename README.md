# GuildRaid 2.4.4

為抄家伺服器設計的公會 / 公會戰系統，Java + Bedrock 跨平台。

## 介面
- Java 版：原生 Paper 26.2 Dialog 公會面板。
- 基岩版：Floodgate/Cumulus 表單面板，與 Java 版共用同一套文案與排版。
- 全繁體中文、EVIL RAID 黑紅金配色（§4/§c/§6/§f/§7/§8），統一前綴 `[公會]`。
- 符號只用基岩版能正常顯示的 ◆ ▲ ● ★ $。
- 開啟 / 點擊 / 成功 / 錯誤 / 邀請 / 擊殺 / 宣戰 / 升級 / 離開皆有音效回饋。

## 玩法
- 公會建立 / 邀請 / 接受 / 離開 / 解散 / 踢人 / 升職 / 降職 / 轉讓會長。
- 公會等級以金錢升級（`/guild upgrade`，從公會銀行扣款），權益隨等級成長（見下方 level.yml）；擊殺經驗只累積抄家分數與統計。
- 抄家分數排行（擊殺 ×3 + 公會戰勝場 ×100 + 等級加成）。
- 公會 K/D、公會戰勝敗與勝率。
- 公會錢包（Vault 經濟，提領職位可在公會設定調整）。
- 公會倉庫：多頁共用箱子 GUI（每頁 45 格，頁數依等級、存取職位可設定），物品存資料庫。
- 公會設定：名稱、前綴、友軍保護、提領/倉庫職位（會長/副會長）。名稱與前綴支援 `&` 色碼（長度不含色碼）；TAB 用 `%guildraid_name%` 顯示公會名稱、聊天用 `%guildraid_prefix%`（舊 `%guildraid_tag%` 仍可用）顯示前綴。
- 公會聊天 on/off 頻道模式、個人設定（聊天/邀請/通知）。
- 公會家：`/guild sethome`（會長/副會長設定）、`/guild home` 傳送（讀取 3 秒、移動/受傷/戰鬥取消，無冷卻）。
- 主選單入口：倉庫、公會家、公會玩家（點成員管理）、公會設定、公會錢包、公會聊天、公會資訊、查看所有公會（分頁）、排行榜、公會戰、外交、個人設定、解散公會。
- 盟友 / 敵對外交關係。
- 公會戰：擊殺計分，目標分數與時間上限可設定，逾時或達標自動結算。
- 同公會友軍傷害保護（可設定）。
- PlaceholderAPI 變數（`%guildraid_*%`）。

## 公會等級（level.yml）
首次啟動自動生成 `plugins/GuildRaid/level.yml`，預設 10 級，每級可自定義：
升級費用 `upgrade-cost`、成員上限 `max-members`、倉庫頁數 `warehouse-pages`、
銀行上限 `bank-limit`（-1 無上限）、抄家分數加成 `raid-score-bonus`、
擊殺經驗加成 `xp-bonus-percent`、盟友上限 `ally-limit`、同時公會戰上限 `war-limit`。
可增減等級數；缺漏欄位沿用上一級；格式錯誤自動改用內建預設。
修改後 `/guild admin reload` 套用。
玩家可用 `/guild level` 查看等級一覽，`/guild info` 顯示目前權益與下一級預覽。

## 資料庫
只支援兩種模式：
- SQLite
- MySQL / MariaDB（透過 MySQL Connector/J）

驅動以 Paper 的 `libraries` 宣告，不打包進插件 JAR。

## 建置
需要 Java 25 與 Gradle，`./gradlew build` 產出 `build/libs/GuildRaid-2.4.4.jar`。
