# X 改版知識庫（my-download）

> 目的：記錄 2026 年 11 月這一輪「App 改成 X 專用」與因應 X 網頁改版所做的需求、異動、
> 觀察到的 X 網頁結構與踩過的坑。下次 X 又改版、或要再調整時，先讀這份。
> 最後更新：2026-11-22（對應 build #323，commit `1f393b8`）。
>
> 這份文件會被打包進 App（`app/build.gradle.kts` 把 `docs/` 當成 assets）。
> App 裡：**設定 → X 改版知識（查看並複製）**，可一鍵複製整份貼給開發者。
> 更新這份文件就會同步更新 App 內的內容（不要另外複製一份）。

---

## 1. 專案與工作流程

- App：Android（Kotlin / Jetpack Compose / WebView / OkHttp），在 WebView 裡跑 x.com，
  注入 JavaScript 做排版、隱藏、手勢、影片偵測與下載。
- **這個環境沒有 Android SDK，無法本機編譯或在手機上測試。** 唯一的編譯檢查是 CI。
  所有 WebView 行為只能靠使用者在手機上回報，所以「診斷記錄」是主要除錯手段（見第 6 節）。
- 使用者長期指示：**每次改完就 commit → 開 PR → squash 合併到 `main` → 等 CI → 主動貼 APK 連結**
  （連結格式 `https://github.com/jimmy0933/my-download/releases/download/latest/my-download-vNNN.apk`，
  檔名、大小、SHA256 都從 `get_latest_release` 讀，不要猜）。使用者不想一再問「好了嗎」。
- CI：`.github/workflows/android-release.yml`，push 到 `main` 就建置、簽章、發佈 tag `latest`。
- 回覆語言：繁體中文，簡短、先講結論。
- 分支規則：開發分支 `claude/mydownload-review-k3voga`。
  - **禁止 force-push**（會被自動分類器擋）。要覆蓋遠端舊 commit 時用
    `git merge -s ours --no-edit FETCH_HEAD` 再一般 push。
  - **每次改動前先 `git checkout -B claude/mydownload-review-k3voga origin/main`**。
    PR 是 squash 合併，若分支還帶著上一個 PR 合併前的 commit，下一個 PR 會「有衝突」。
    遇到時：`cherry-pick` 自己的 commit 到最新 `origin/main` 再重送。
- 只改文件也會觸發一次建置（會產生新的 APK 編號，內容不變）。

---

## 2. 使用者需求清單（依主題）

### 2.1 App 定位
- 改成 **X 專用**：拿掉網址列、分頁入口、三點選單、書籤切換鈕。
- 工具列重新設計為 6 顆大按鈕：返回、X 首頁、X 書籤、重新整理、下載管理、設定。
- 新安裝仍要能**登入 X**（含 Google / Apple 這類彈出視窗登入）。
- 下載管理頁：拿掉「貼上連結 / 解析下載」區塊，每筆縮成一小列 + 預覽圖 + 圖示按鈕；
  切到下載管理時，檔案已不存在的「完成」紀錄自動清除。

### 2.2 清單頁（首頁 / 書籤 / 讚）
- 隱藏 X 底部導覽列與右下角浮動發文鈕。
- **外部網站連結不准點**：擋下並顯示提示，1 秒後自動消失（含廣告）。
- 點清單裡的影片：**另開新分頁播放**，清單頁完全不動；按返回只關掉分頁，位置不跑。
- 點影片時盡量跳過「貼文頁」，直接進播放頁（加速）。
- 清單捲動要順（不能因為我們的腳本變卡）。

### 2.3 播放頁（/mediaviewer）
- 愛心、收藏要顯示；回覆、轉貼、分享、觀看數依設定隱藏。
- 作者資訊：**只留頭像**；名稱、@帳號、內文、「顯示更多」、「翻譯自…」、藍勾勾、「跟隨」鈕都隱藏。
- 點頭像：進作者個人頁；返回先回到影片，再返回才回清單。
- 直向、橫向都要處理（座標規則分開）。
- 全螢幕要真的填滿；X 原生進度條要永遠藏起來（連換影片時也不能閃），改用自訂進度條，
  位置不要貼著按鈕；點影片最下方也要能叫出進度條。
- 影片放大狀態下，左右各連點兩下仍要能快轉 / 倒退 10 秒。
- 下載鈕與全螢幕鈕合併成**同一顆可拖曳的膠囊**（`MovableVideoControls`）：左邊綠色圓形下載、右邊全螢幕，
  整顆一起拖、位置依直 / 橫向各存一份（沿用 `floatingFullscreenPosition`）；沒有影片可下載時只顯示全螢幕。
  膠囊現在有三顆：綠色實心箭頭＝下載這部影片、影片庫圖示（`VideoLibrary`）＝下載管理、全螢幕；
  工具列的下載管理鈕也改用同一個影片庫圖示，避免和「下載」箭頭混淆。
  設定 →「浮動膠囊」可調整透明度（10～100%，預設 85%），卡片內有即時預覽。
- 換上下一部影片：維持 X 原生的推薦順序（不要改成清單順序）。

### 2.4 下載
- 下載要有聲音（HLS 影音分離需合併）；品質清單要顯示預估檔案大小；
  要能在設定查看診斷記錄、能複製貼給開發者。
- 手機空間不足要給明確訊息。

---

### 2.5 設定頁整理（2026-11-22）
從設定移除、改為「App 固定行為」或已失效的項目（資料結構 `XDisplayOptions` 沒刪，舊的儲存值在
`xDisplayScript` / `xVideoProgressScript` 內一律當作 false，不會再暗中生效）：
- 底部導覽列整組 7 個開關（整排、Home、搜尋、Grok、聊天、通知、底部分享）→ 底部導覽列與發文鈕現在固定隱藏。
- 「觀看圖片／影片時隱藏文字說明 / 標題」→ 只對舊的 `#layers [role=dialog]` 檢視器有效，`/mediaviewer` 不適用。
- 「播放時隱藏進度條下方資訊 / 只隱藏影片下方內文 / 只隱藏影片下方作者／標題」→ 播放頁現在固定只留頭像
  （`X_MEDIAVIEWER_INFO_SCRIPT`）。
- 「隱藏進度條旁的作者頁按鈕」→ 同上，且會和「點頭像進作者頁」衝突。
- 新安裝的預設：「隱藏 X 原本進度條」與「顯示新版進度條」預設為開（已存過的設定不變）。
- 仍保留且有效：下載位置、阻擋廣告頁（說明已改）、下載／全螢幕膠囊透明度、影片播放器、X 文字大小、
  隱藏回覆 / 轉發 / 觀看次數 / 分享、X 進度條（原生隱藏 / 新版進度條 / 自動隱藏秒數）、顯示愛心 / 收藏、
  影片底部隱藏觀看次數 / 分享、影片修復、重設 X 網站資料、診斷記錄、X 改版知識。

---

## 3. 重大設計決策與原因

| 決策 | 原因 |
|---|---|
| 清單影片用「另開檢視分頁」，不是在同頁開 | X 在同頁返回時會重建清單並反覆重新量測高度，位置在返回後 1.5～3 秒會被推走數千像素，**無法靠追位置修好**。另開分頁讓清單 WebView 完全不動。 |
| 返回鍵一次跳過所有 viewer 歷史（`goBackOrForward(-n)`） | 在播放頁上下滑換片時，X 每換一部就 push 一筆歷史，單次 `goBack()` 會退到上一部影片而不是清單。 |
| 隱藏按鈕改用「文字 / 位置 / aria-label」判斷 | 新版 X 幾乎沒有穩定的 `data-testid`。 |
| 外部連結用「頁面層擋點擊 + 原生層擋導向」兩層 | 廣告常是 X 自己的程式導頁或開新視窗，只擋 `<a>` 點擊不夠。 |
| 清單捲動時不掃 DOM（`viewerPossible()`） | MutationObserver 在 X 捲動時每 0.14 秒觸發一次全頁掃描，造成卡頓。 |
| 雙擊快轉不再因放大而停用 | 平移 >24px、縮放是雙指，本來就不會被當成點擊。 |

---

## 4. X 網頁結構觀察（2026-11，會再變，改版先重驗）

- **路由**：影片播放頁是 `/<handle>/status/<id>/mediaviewer`（可帶 `?source=home`）；
  舊的 `vss-scroll-view` / `immersive-viewer` / `#layers [role=dialog]` 容器**在這個路由不存在**。
  所有「是否在播放頁」的判斷要認這個路由（`XMediaNavigation.mediaPath`、各腳本的 regex、
  `X_DEDICATED_X_VIDEO_VIEWER_SCRIPT`）。
- **按鈕只有 aria-label，沒有 data-testid**：愛心 `"N 喜歡. 喜歡"`、收藏 `"N 書籤. 加入書籤"`、
  影片控制 `"影片控制"`、拖曳條 `"搜尋滑桿"`、回覆 / 轉貼 / 分享等同理。
  → 用 `[aria-label*="喜歡"]`、`[aria-label*="書籤"]` 等比對。
- **貼文 `<article>` 沒有 `data-testid="tweet"`**：用 `article`。找貼文編號時
  `<time>` 外的連結不存在 → 用任何 `a[href*="/status/<id>"]`（排除 article 內 `role=link tabindex` 的被引用貼文）。
- **清單影片上蓋一顆 `button[aria-label="查看媒體"]`**（absolute 覆蓋）。舊邏輯把它當成「別的可點元素」略過，
  導致攔截失效。純圖片貼文也有類似按鈕，需另外確認貼文內有 `video`。
- **控制列閒置淡出**：淡出的是**包含 `<video>` 的上層容器**（opacity 0）。
  Android 影片是獨立圖層，不受祖先 opacity 影響，所以影片看得到、按鈕卻透明。
  → 強制「含愛心 / 收藏的祖先」`opacity:1!important`，**不能**排除含 video 的容器。
- **底部導覽列**是膠囊形、不是 `[data-testid=BottomBar]`；**發文鈕**不吃 `a[href^=/compose]` 等選擇器。
  最後用：`nav:has(a[href="/home"]):has(a[href^="/notifications"])` 之類 + 「右下角小型 fixed 元素」位置偵測。
- **作者頭像**：圖片有時是佔位圖，`src*=profile_images` 在剛載入的第一部影片對不上 →
  改用「手指位置底下的小正方形圖片 / 背景圖」判斷。
- **廣告**：常用 X 自己的 JS 導頁或 `window.open`，不一定有 `<a href>` 外部連結。
- **返回清單**：X 先把位置還原正確（約 0.5 秒），之後重新量測上方貼文高度，
  在約 1.5～3 秒把畫面推走，再慢慢拉回。**不要試圖追位置**，用另開分頁避開。
- `t.co` 是 X 的外部連結包裝，要當外部網站擋。
- Google 會拒絕在內嵌 WebView 登入（可能顯示「不安全的瀏覽器」）→ 建議用帳密 / Email 登入。

---

## 5. 程式地圖

`app/src/main/java/com/jimmy/mydownload/`

| 檔案 | 內容 |
|---|---|
| `MultiTabBrowser.kt`（最大，~2700 行） | 瀏覽器本體、分頁狀態、輪詢迴圈（`LaunchedEffect(visible, selected.id)`）、返回、匯入。 |
| `XDisplayScripts.kt` | 注入腳本：按鈕／文字顯示、字級、愛心書籤。 |
| `XPlayerPageScripts.kt` | 注入腳本：X 影片頁的縮放、全螢幕、橫向、雙擊快轉、播放頁判斷。 |
| `XViewerTabScripts.kt` | 注入腳本：內建播放器底下的播放分頁、版面診斷。 |
| `XListScripts.kt` | 注入腳本：清單滑動、「上次看到」、上下一則影片。 |
| `VideoControls.kt` | 浮動膠囊。 |
| `XVideoProgress.kt` | 自訂進度條、藏原生拖曳條的 CSS、單點叫出進度條的邏輯（含點影片下方 140px）。 |
| `DownloadService.kt` | 前景服務、HLS 下載 / 合併（`MediaExtractor`/`MediaMuxer`）、空間檢查。 |
| `StreamResolver.kt`, `MediaCandidateResolver.kt`, `BrowserVideoDiscovery.kt` | 影片來源偵測、品質清單與大小預估、主影片 ID 對應。 |
| `MainActivity.kt` | 下載管理頁（緊湊列、預覽圖 `DownloadThumb`、清除不存在的檔案）、設定、分享連結直接解析。 |
| `DownloadSettingsScreen.kt`, `DownloadSettings.kt` | 設定與「診斷記錄」檢視 / 複製 / 清除。 |
| `AppLog.kt` | 診斷記錄（見第 6 節）。 |
| `XMediaNavigation.kt` | 媒體路由判斷（`isMediaViewer`），有單元測試。 |

重要的腳本常數 / 函式（搜尋名稱即可定位）：

- `X_DISPLAY_SCRIPT`：隱藏規則（底部導覽、發文鈕、回覆 / 轉貼 / 分享 / 觀看數的 aria-label 版本、
  右下角浮動鈕位置偵測 `data-mydownload-fab`）。
- `X_VIDEO_NATIVE_ACTION_VISIBILITY_SCRIPT`：愛心 / 收藏保護；只在可能有播放頁時掃描；
  含 `html[data-mydownload-actions-route="1"]` 的強制不透明規則。
- `X_VIEW_IN_TAB_SCRIPT`：清單點影片 → 取得作者 + 貼文編號 → `mydownloadviewer://open?u=…`
  （直接播放頁，5 秒內沒有 `<video>` 就退回貼文頁）；同一支腳本也負責**外部連結點擊封鎖**
  （`[MDEXT]`）與診斷日誌（`[MDVIT]`）。
- `X_MEDIAVIEWER_INFO_SCRIPT`：播放頁隱藏名稱 / 內文 / 藍勾勾 / 跟隨鈕；頭像點擊進作者頁。
  直向與橫向比例不同（橫向 `within` 起點 0.2、左側 0.5；直向 0.35、0.4）。
- `xMediaviewerFillScript`：播放頁全螢幕填滿（每張卡片各自縮放）。
- `X_VIDEO_DOUBLE_TAP_SEEK_SCRIPT`：左右連點兩下 ±10 秒；放大時也有效。
- `X_MEDIA_PINCH_ZOOM_SCRIPT`：雙指縮放。
- `X_LAYOUT_DIAG_SCRIPT`：播放頁版面診斷。
- Kotlin 端：`openViewerTab`、`closeViewerTab`、`closePopupTab`、`popupParents`（登入彈出視窗）、
  `goBackPreservingScroll`、`restoreScroll`（等位置穩定才顯示）、`isBlockedExternal`
  （`shouldOverrideUrlLoading` + `onPageStarted`）、`showBlockedLinkToast`（1 秒 Toast）、
  `spaNavigate`（首頁 / 書籤鈕在頁內跳轉，不重新載入）。

---

## 6. 診斷系統（除錯主要手段）

「設定 → 診斷記錄」可複製貼給開發者。標籤：

記錄裡的檔案名稱、標題、貼文 ID 與影片 ID 一律遮蔽成 `***`（`AppLog.maskNames`，寫入與顯示時都會套用），新增記錄時不要繞過它；要截斷網址時先遮蔽再截。

| 標籤 | 內容 |
|---|---|
| 下載 / 合併 | HLS 片段數、是否 fMP4、音訊清單、合併軌道與首個樣本時間、錯誤。 |
| 偵測 | 影片 ID 對應（`strict`、已捕捉 / 關聯 / 使用）。 |
| 版面 | 播放頁 JSON：路徑、視窗大小、`data-mydownload-*` 屬性、影片 / 愛心 / 收藏矩形、被哪一層藏起來（`DIV:block/visible/0`）。 |
| 返回 | 「按返回 從 … 退 N 步 到 … 已存 Y」與返回後 0.5/1.5/3 秒的實際 Y；「點清單影片 → 開檢視分頁」；「播放頁沒有影片，改走貼文頁」。 |
| 點擊 | 頁面內 `console.log('[MDVIT] …')` 轉成的記錄：腳本安裝、原始 touchstart / pointerdown / click、攔截的判斷與略過原因、`擋下外部連結 / 跳轉`、`頭像探測 橫/直 命中/沒中 + 元素鏈`。 |
| 設定 | 設定變更。 |

**原則：改不好時先加診斷，不要連猜好幾版。** 這輪「點清單影片沒另開分頁」就是靠
逐層加記錄才找到三個不同原因（見第 7 節）。頁面端要寫入診斷記錄，用 `console.log('[MDVIT] …')`，
`WebChromeClient.onConsoleMessage` 會轉進 `AppLog`。注意頁面端的 rate limit 不要把同一次點擊的
後半段記錄吃掉。

---

## 7. 踩過的坑（按問題整理）

1. **愛心 / 收藏在直向消失**：不是被「隱藏」，而是被閒置淡出（含影片的祖先 opacity 0）。
   先以為是 `[aria-label*="timeline"]` 的整頁隱藏規則誤傷，那條確實該縮小，但真正原因是淡出。
2. **強制按鈕不透明後，轉貼 / 分享鈕「跑出來」**：它們原本也是被淡出蓋住，不是被隱藏；
   設定裡的隱藏開關靠 `data-testid`，對新版完全沒效 → 補 aria-label 版本。
3. **發文鈕每版都擋不到**：選擇器全猜錯。診斷「角落」記錄顯示右下角元素鏈，再用位置偵測。
4. **點清單影片沒另開分頁（三層原因）**：
   - ① `article[data-testid="tweet"]` 找不到貼文（靜默回傳 null，所以連「略過」記錄都沒有）；
   - ② 影片上的「查看媒體」按鈕被當成其他可點元素；
   - ③ 沒有 `<time>` 連結、備用連結的 regex / 排除條件太嚴。
   → 教訓：**每個提早 return 都要有記錄**，否則看不出卡在哪。
5. **返回位置不穩**：見第 4 節。連續三版想「追位置」都徒勞，改用另開分頁。
6. **返回退到上一部影片**：換片 push 歷史；用 `goBackOrForward(-n)`。
7. **清單捲動卡頓**：觀察者每 0.14 秒全頁掃描、發文鈕偵測每 5 秒打近百個 `elementFromPoint`。
   改成只在可能有播放頁時掃、發文鈕只在沒找到時偵測。
8. **頭像第一部影片點不了**：`src*=profile_images` 對不上，改用座標底下的小正方形圖。
9. **診斷 JSON 的 `acts` 裡出現 `DIV:block/visible/0`**：就是淡出的證據，記得看這個欄位。
10. **PR 有衝突**：分支沒重新從最新 `origin/main` 開（見第 1 節）。
11. **Kotlin raw string（`""" … """`）**：`$` 後面接識別字會被當樣板；JS 正則裡的 `$/`、`$)` 是安全的。
    寫 JS 正則的反斜線時，Python 產生檔案要用 `\\/` → 檔案內才是 `\/`。
12. **協程**：`async` 必須在 `coroutineScope { … }` 的 receiver 內呼叫（CI 抓過編譯錯誤）。
13. **雙擊快轉**：X 自己的雙擊追蹤會和我們配對，導致隨機大跳躍；已有 `guardNativeSeek` / 過期目標防護，
    不要輕易拿掉。放大時的停用判斷已移除（本輪）。
14. **連續瀏覽幾部之後，下載會抓到之前抓過的影片**：播放頁卡片沒有 poster、來源是 blob，影片 ID 只能靠
    `recentSegmentId`（看 `performance.getEntriesByType('resource')` 最近的片段）。**瀏覽器的 resource timing
    緩衝只有 250 筆，滿了就不再記錄**，之後「最近 12 筆」其實是舊資料。修法：`setResourceTimingBufferSize(5000)`、
    `resourcetimingbufferfull` 時 `clearResourceTimings()`，並優先看最近 10 秒內的片段
    （`BrowserVideoDiscovery.ACTIVE_VIDEO_SCAN_SCRIPT`）。診斷看「偵測」記錄的 `影片ID`。
15. **下載檔名要用影片內文**：`VideoTitle.preferred` 本來就優先用貼文內文，但播放頁卡片不是 `<article>`、
    內文也沒有 `tweetText` 標籤，讀不到就退成「X影片」。現在 `ACTIVE_VIDEO_SCAN_SCRIPT` 內的
    `mediaviewerText()` 取「含該影片與愛心鈕、且不含別的影片」的卡片文字（排除按鈕、進度條、作者名稱 / 帳號連結、
    數字、時間、「顯示更多」等），讀 `textContent`（不受我們自己的 `visibility:hidden` 影響）。檔名最多 78 字。

---

## 8. 下次 X 改版的檢查清單

1. **先看診斷記錄**，不要先改程式。要使用者：重開 App → 做一次問題操作 → 複製「點擊 / 返回 / 版面」。
2. 確認路由：播放頁是不是還在 `/…/mediaviewer`？有沒有新的路由或容器？
   更新 `XMediaNavigation`、`X_DEDICATED_X_VIDEO_VIEWER_SCRIPT` 與各腳本 regex。
3. 確認 **`article` 與按鈕的標記**：`data-testid` / `aria-label` 變了嗎？
   （愛心 / 收藏 / 分享 / 轉貼 / 回覆 / 查看媒體 / 影片控制 / 搜尋滑桿 / 藍勾勾 `icon-verified`）。
4. 清單點影片攔截：看「點擊」記錄是哪一步略過（`在貼文內`、`命中`、`略過:…`、`攔截成功`、
   `點清單影片 → 開檢視分頁`）。
5. 隱藏項目（底部導覽、發文鈕、跟隨、名稱 / 內文）：用文字 / 位置規則，必要時看「角落」類診斷。
6. 返回：看「按返回 … 退 N 步」與 0.5/1.5/3 秒的 Y。
7. 外部連結：看「擋下外部連結 / 跳轉 / 頁面載入」記錄。
8. 效能：改完觀察清單捲動；任何新的全頁掃描都要加「只有需要時才跑」的條件與節流。
9. 橫向與直向都要測；第一部影片與滑到下一部都要測。
10. 改完一律 commit → PR → squash → 等 CI → **主動**貼連結與測試步驟。

---

## 9. 已知限制與待驗證

- 以下是依日誌推論的修法，**尚未在手機上確認**：頭像點擊（直 / 橫）、橫向隱藏區域比例、
  直接載入播放頁的成功率（失敗會自動退回貼文頁）、放大時雙擊快轉的手感。
- 播放頁隱藏名稱 / 內文靠輪詢（約 1 秒），換片時可能先閃一下才消失。
- 外部連結封鎖只在清單頁（首頁、書籤、讚）生效；登入頁不受影響。
- 隱藏規則靠文字與位置，X 改字樣或排版可能失效。
- Google 登入在 WebView 可能被拒。
- 部分 HLS 下載仍可能沒有聲音（沒抓到主播放清單）；大檔下載受手機空間限制。

## 陷阱：檢視分頁殘留 → 「最多可同時開啟 12 個分頁」
- 重啟後 `parentTabId` 不會還原，舊的檢視分頁永遠關不掉，累積到 12 個後點清單影片毫無反應。
- 對策：啟動只保留主分頁；`openViewerTab` 開新分頁前先關掉非主分頁/非祖先分頁；Home/書籤鈕用 `openMainPath`（回主分頁並關掉其他分頁）。

## 陷阱：下載的影片沒有聲音
- X 的音訊是獨立的 `/mp4a/` 播放清單。若沒擷取到 master 清單，畫質選項就沒有 audioUrl → 靜音。
- 對策：`MediaCandidateResolver.inspect` 把播放器自己請求過的 `/mp4a/` 清單（同影片 ID）補成 audioUrl，並排除 mp4a 本身當畫質選項。

## 陷阱：播放頁作者名稱/說明時隱時現
- X 在首支影片載入、點擊影片時會重建疊層，App 每秒輪詢來不及重新隱藏。
- 對策：`X_MEDIAVIEWER_INFO_SCRIPT` 以 MutationObserver（略過自家進度條）＋點擊後 0/150/500ms 重新掃描。

## 陷阱：路徑大小寫 mediaViewer / mediaviewer
- X 載入後會把網址改成 `/mediaViewer`（大寫 V）。所有 `/mediaviewer` 的比對（JS regex 與 Kotlin `contains`）都必須不分大小寫，否則第一則影片的隱藏/進度條等功能都不會啟動，滑到下一則（網址變回小寫）才生效。

## 陷阱：隱藏的作者名稱/說明仍可點進內頁
- 隱藏元素加 `pointer-events:none`、一併隱藏其外層連結（小於 140px 且不含 video/按鈕/圖片），並在 document capture 階段攔截落在隱藏區域的 click（按鈕、喜歡/書籤、頭像除外）。

## 陷阱：播放頁誤觸連結跳進內頁
- 日誌曾看到在 /mediaViewer 點到 `A` 元素後路徑跳到別的貼文。播放頁一律攔截 trusted 的連結點擊（按鈕/進度條除外；App 自己的頭像 `a.click()` 為非 trusted 放行）。
- 診斷：每則影片載入 1.5 秒後記錄 `[MDVIT] 可點元素 …`（仍可點的連結/按鈕與位置），被攔下的點擊記 `擋下連結點擊`。

## 陷阱：雙擊快轉偶爾亂跳很遠
- 畫面上蓋著大型作者/貼文連結（`a`），舊的 `validTarget` 一律排除 `a`，雙擊落在連結上時我們不處理，X 自己的雙擊快轉（無保護）就跳很遠。現在只排除小於 110px 的連結（頭像）。
- 校正（`guardNativeSeek`、超跳還原）原本只檢查 300/750/800ms，長影片 seeking 超過這時間就放棄；改為最多檢查到 4 秒。

## 陷阱：快轉後又被拉回去
- `guardNativeSeek` 以點擊當下的（可能過期的）`currentTime` 推算預期位置，我們剛做完的快轉在 seek 完成後被誤判成「X 自己亂跳」而被還原。對策：我們 8 秒內 seek 過就完全不介入；校正延遲維持 300/750/800ms，不再拉長到 4 秒。

## 陷阱：X 原生進度條隨機跑出來
- `data-mydownload-hide-x-timeline` 會在「目前影片暫時未知」時被 `clearNative()` 清掉，隱藏標記過的原生軌道、播放器內滑桿的 CSS 因此暫時失效。這兩條規則改綁 `timeline-pref`（只跟設定走、播放中不會被清掉）。

## 陷阱：點頭像進作者頁後返回，回到錯的影片
- X 前往作者頁時會「取代」目前影片的歷史紀錄，系統返回就跳到更早的另一支影片。對策：`TabViewState.clipBeforeProfile` 記住離開前的影片網址，返回時直接 `loadUrl` 該影片（日誌：`從作者頁回到影片`）。

## 陷阱：轉向後頭像點不到
- X 在控制列隱藏/轉向時把頭像連結設成 pointer-events:none，`elementsFromPoint` 找不到；而雙擊快轉腳本又把這次點擊當成影片左側點擊並吃掉 click。對策：頭像點擊改用連結本身的幾何範圍（含 8px 邊距）判斷，快轉腳本遇到頭像範圍直接不處理。

## 功能：喜歡/書籤清單的影片上下滑沿清單順序
- 僅限父分頁為 `/i/bookmarks` 或 `/<handle>/likes` 的檢視分頁（首頁不做）。`X_LIST_SWIPE_SCRIPT` 攔截垂直滑動（不讓 X 捲推薦內容），丟出 `[MDLIST] next|prev`；`stepListVideo` 對（暫停中但仍存活的）清單分頁執行 `xListNeighborScript` 取得前/後一則「有影片」的貼文，再把檢視分頁 `loadUrl` 成該則 `/handle/status/ID/mediaviewer`（5 秒沒影片則改走貼文頁）。
- 已知限制：清單分頁暫停/未附著時，X 不會再載入更多貼文，所以只能切到「已載入」的鄰居；到底會顯示「已是清單最後一則」。返回時清單已捲到最後看的那則。
- 此功能曾做過三次都被還原（不穩）；若再出問題，先看 log 標籤「返回」的 `清單下一則 … 結果=`。

## 陷阱：「喜歡/書籤」其實是 /i/history 與 /i/history/likes
- 使用者實際的書籤/喜歡清單路徑是 `/i/history`（書籤分頁）與 `/i/history/likes`（喜歡分頁），不是 `/i/bookmarks`、`/<handle>/likes`。所有「清單頁」判斷（點擊開檢視分頁、封鎖外部連結、清單內上下滑）都要同時涵蓋這兩個路徑。

## 陷阱：從作者頁返回後影片沒載入（無法播放）
- 以 `loadUrl(clip)` 重新載入播放路由時，X 偶爾不渲染 `<video>`（冷載入問題）。所有重新載入播放頁的地方都要掛 `viewerNoVideoFallback`：4 秒內沒有 video 就改走貼文頁並讓自動進入播放器接手。

## 陷阱：開啟播放頁後影片停住、沒有進度條
- 冷載入 X 播放路由時可能「有 video 元素但沒資料、沒控制鈕」（半水合）。`viewerNoVideoFallback` 現在 5 秒後檢查：沒 video → 改走貼文頁；有 video 但 readyState<2 或沒有播放/靜音按鈕 → 先重新載入一次，6 秒後仍不行再改走貼文頁；暫停在 0 秒則順手 `play()`。開檢視分頁、清單上下切換、作者頁返回三處共用。

## 效能：隱藏作者/說明的 MutationObserver 不可掃整頁
- 每次 DOM 變動都掃整頁文字節點（含 getBoundingClientRect）會讓播放頁變卡（剩餘時間、計數器一直在更新）。改為只處理「新增的節點」子樹、略過 video/按鈕/滑桿/自家進度條與純文字更新，且 160ms 節流；點擊後的補掃（0/150/500ms）才做整頁。

## 圖片放大
- `X_MEDIA_PINCH_ZOOM_SCRIPT` 的目標元素除了 `video,img` 也包含 `div[style*="background-image"]`（X 新版圖片可能是背景圖）；放大後的圖片（非 video）支援單指拖曳（`mode='pan1'`），影片仍只允許雙指。

## 效能：診斷日誌與週期掃描
- `AppLog.log` 會在 WebView 的 console 回呼（UI 執行緒）被呼叫，每次點擊都會寫檔，偶爾還整檔重寫（裁切）→ 觸控卡頓。改為單一背景執行緒依序寫入（時間格式也在該執行緒，因 SimpleDateFormat 非執行緒安全）。
- 播放頁「隱藏作者/說明」整頁掃描：由每秒改為每 ~5 秒（進入新網址的前 3 秒仍每秒），平時靠 MutationObserver 與點擊後補掃。
- 版面診斷 `X_LAYOUT_DIAG_SCRIPT` 改為約每 15 秒一次。

## 首頁/清單影片的原生進度線
- 清單影片點擊會開 App 的檢視分頁，X 內嵌播放器的進度線（aria-label「搜尋滑桿」，role=slider）沒有用途，於 `timeline-pref` 開啟時以 CSS 隱藏 `article` 內的該滑桿（音量滑桿除外）。樣式表版本改為 v5（移除 v4），已開著的頁面重新整理後生效。

## 試用：原生播放器（設定 →「用手機原生播放器播放」，預設關）
- 只作用在從清單開的檢視分頁（`parentTabId != null`）的 /mediaviewer。X 播放頁仍在底下載入（每秒靜音並暫停），用來取得串流網址、按讚/書籤、清單順序。
- 來源：`resolveNativeStream` 以下載同一套「目前影片 media ID ↔ 已捕捉網址」配對；優先 master m3u8（含音訊），其次 MP4，再其次 avc1 變體 + mp4a 音訊（MergingMediaSource）。
- 手勢：單擊顯示控制列；雙擊左/右 ±10 秒、中間暫停/播放；上下滑：書籤/喜歡依清單順序（`stepListVideo`），首頁捲動 X 播放頁到上/下一張卡片＝X 推薦（`stepXFeed`）。右上角地球鈕切回網頁；播放錯誤自動切回網頁並提示。
- 日誌標籤「原生播放」。Media3 1.4.1。
- 設定「用哪個播放器」：App 內建（預設，可上下滑）、每次詢問、或已安裝且能開 https 串流的 App（VLC、MX Player…；Manifest `<queries>` 需含 https + video/* 與 m3u8 MIME）。外部播放器以 ACTION_VIEW 開 master m3u8／MP4，只播單支；需分離音訊（變體+音訊）的情況仍用內建播放器。
- 內建播放器改用 My Player（jimmy0933/my-player）的 ViewerScreen 操作：TextureView（才能用 graphicsLayer 放大）、單擊叫出時間＋細進度條（3 秒自動隱藏）、中間點暫停、左右 30% 雙擊 ±10 秒（第一下只叫出控制）、左右拖曳即時快轉（65ms/px）、上下滑 >85dp 換片、雙指放大平移、放大時雙擊還原。程式在 `NativeXPlayer.kt`（`NativePlayerMath` 與 My Player 的 PlayerMath 相同）。
- 換片加速：滑動後 `pollNativeStream` 每 300ms 找新影片來源（不再等每秒輪詢）；切換期間原生畫面保留上一支（暫停＋轉圈），不閃回 X 網頁；`NativeEntry.mediaId` 防止剛滑動時 DOM 仍指向舊影片而重播同一支。
- 原生畫面右側喜歡/書籤：`nativeActionScript` 找畫面內 X 的喜歡/書籤按鈕（aria-label「已喜歡」「已加入書籤」判斷狀態），以 `tapWebView` 真實點擊底下網頁的按鈕，0.9 秒後更新圖示；每 ~5 秒同步一次狀態。

## 陷阱：離開瀏覽畫面（下載選畫質、下載管理、設定）回來後，X 播放頁回到第一張卡片
- WebView 被拆下再裝回時，X 播放頁的捲動容器被夾回 0，網址也跟著變回最早那支，於是上下滑又播到看過的影片。對策：檢視分頁每秒記錄捲動位置（`viewerScrollTop`），重新附著後 0.3/0.9/1.8 秒還原（3.5 秒內不記錄，避免記到被夾回的 0）。日誌「還原播放頁位置」。
- 黑屏保護：`NativeXPlayer` 以 `onRenderedFirstFrame` 計數；開始後 4.5 秒沒畫面就改用 `fallbackVideo`（≤1080p 的 avc1 變體＋mp4a 音訊），再 6 秒仍沒畫面就切回網頁。log「畫面 寬x高 編碼」記錄實際播放的畫質。

## 方向：只用內建播放器，不顯示 X 網頁播放頁
- 使用者要求：播放一律用內建播放器、不再自動切回網頁。`useNativePlayer` 預設開。檢視分頁在原生模式下永遠被覆蓋：找到來源前是黑底轉圈，之後是 `NativeXPlayer`；播放錯誤或黑屏只在播放器上顯示訊息（上下滑換下一支），已移除地球鈕與自動切回網頁。X 網頁仍在底下載入，用來找來源、喜歡/書籤與換片。
- 有字幕的影片 master 在 `/pl/s0/`，內建播放器播不出畫面 → 直接用 avc1 變體＋音訊（master 當備援）。
- 首頁上下滑：改為把上/下一張卡片（video 往上找到高度 ≥ 0.9 倍捲動區的祖先）精準對齊捲動區頂端，`behavior:'instant'`；以視窗高度捲動會累積誤差停在兩張卡片中間。log「首頁推薦下一則 card i/n」。

## 喜歡/書籤清單上下滑不限則數
- 清單分頁在背景是暫停且未附著，X 不會載入下一頁。`xListNeighborScript` 往後找不到鄰居時把最後一則捲進畫面並回傳 `more`；`stepListVideo` 便把清單 WebView 附著到 host 最底層（被播放頁蓋住、看不到）、onResume、靜音其影片，每 0.9 秒重試，最多 12 次，之後才提示「已是清單最後一則」。

## 陷阱：清單快速上下滑時「亂跳」回舊影片
- 每次換片都排了 `viewerNoVideoFallback`（5 秒後檢查），滑得比 5 秒快時，舊檢查晚到仍對「目前」頁面 reload / 改走舊影片的貼文頁。且原生模式下網頁影片被我們暫停，檢查誤判 stuck。對策：網址已不含該 postId 就放棄；原生播放器已有此頁來源時不檢查。
- 內建播放器進度條前加播放／暫停鈕。
- 換片卡住：原生模式每秒把網頁影片「暫停」，若在 X 尚未請求新卡片的播放清單前就暫停，X 不會抓來源，換片就停住。改為：目前頁尚未找到來源時只靜音不暫停，找到後才暫停。找不到來源時 log「等待 X 載入影片來源」。
- 內建播放器左下顯示作者頭像（`nativeActionScript` 回傳 `av:{h,src}`，以無函式庫的 `RemoteAvatar` 下載顯示）。點頭像 → 在底下網頁點作者連結（SPA）→ 網址變作者主頁時原生覆蓋層讓出（`onProfile`），可正常瀏覽；返回走 `clipBeforeProfile` 重新載入原影片，內建播放器接手。
- 返回堆疊（`TabViewState.returnStack`，取代 `clipBeforeProfile`）：影片→作者主頁時推入該影片；作者主頁→其影片時推入主頁。返回時依序 loadUrl 退回（3 秒內不再推入），堆疊空了才關閉檢視分頁回清單。log「回到上一頁」。
- 不播舊片：`NativeXPlayer` 的開播 effect 以 `(stream, loading)` 為鍵，`loading`（目前頁尚未找到來源）時只暫停、不開始播放；否則從作者主頁進影片或返回時會先播一小段上一支。
- 無法播放的卡片（廣告、只有圖片）：換片後首頁約 2.7 秒、清單約 5 秒仍找不到來源，就往同方向自動跳過，最多連跳 3 張。log「這張沒有可播影片，自動跳過」。
- 廣告直接跳過：`stepXFeed` 選目標卡片時判斷廣告（卡片文字有「推廣／廣告／贊助／Promoted／Sponsored／Ad」標示，或卡片範圍內沒有喜歡／書籤按鈕——以位置判斷，因按鈕可能不在卡片元素內），是廣告就繼續往同方向找，最多 5 張。log「跳過廣告=n」。

## 原生播放流暢度（v373+）
- ExoPlayer 起播緩衝 2.5s → 0.6s（卡頓後 5s → 1.5s），換片更快出畫面。
- 共用磁碟快取 300MB（cacheDir/native_player，LRU）：上一則 / 從作者頁返回時直接從快取播。
- 換片輪詢 300ms → 200ms；自動跳過門檻維持約 2.8s（首頁）/ 4.8s（清單）。
- 移除每則影片的「可點元素」診斷傾印（每則多一次全頁 querySelectorAll + getComputedStyle）。

## 內建播放器：單點播放/暫停、進度條位置（v374+）
- 單點畫面任何位置＝播放/暫停（並叫出控制列）。左右兩側單點會等 310ms，若是雙擊則改為 ±10 秒。
- 設定「進度條位置」(x_native_timeline_lift, 0–240dp, 每 8dp 一格)：控制列與作者頭像一起往上移。

## 設定精簡（v376+）
- 內建播放器固定開啟（useNativePlayer 讀取時一律 true），移除開關。
- 移除只作用在 X 網頁播放器的設定 UI：X 播放進度條（隱藏原本／新版進度條／自動隱藏）、影片底部愛心／收藏顯示、影片底部觀看次數／分享。偏好值保留在 prefs，行為不變（播放頁已被內建播放器蓋住）。
- 移除多餘的「儲存目前設定」按鈕（變更即自動儲存）。

## 首頁貼文的隱藏回覆／轉發／觀看／分享失效（v377+）
- X 新版行動網頁在首頁貼文的操作鈕也拿掉了 data-testid（只剩 aria-label，如「12 回覆。回覆」），舊的 [data-testid="reply"] 等規則失效。
- 補上以 aria-label 比對的規則（排除喜歡/書籤與發文框的 tweetButton），並在非貼文頁記一次「貼文按鈕」診斷（testid:aria-label:display）。
- 注意：selectors 以逗號合併成一條 CSS 規則，任何一個無效選擇器會讓整條失效。

## 單點暫停只在畫面中間（v378+）
- 使用者回報：雙擊兩側快轉常變成暫停。兩側 30% 單點只叫出控制列，不再延遲後切換播放；播放/暫停只在中間 40%。
- v379+: 播放/暫停再縮到畫面正中央（橫向中間 50%、縱向 28%–64%），進度條附近、上方與兩側單點只叫出控制列。

## 內建播放器 UI 流暢度（v380+）
- 上下滑時畫面跟著手指移動（0.55 倍）；確定換片時往上/下滑出並淡出，新片 stream 到了（loading=false）再淡入；2.5 秒沒換成功就彈回。換片時有輕微震動回饋。
- 控制列改淡入淡出，頭像位置以動畫移動。
- 進度更新：控制列顯示時 100ms、隱藏時 400ms。
- 作者頭像記憶體快取（48 張），滑回同作者立即顯示。

## 下載整理 MP4 需要的空間減半（v381+）
- 舊：整理前要求 原始檔×2 + 音訊 + 64MB（30 分 1080p 約 886MB → 要 1.86GB）。
- 新：MP4 驗證成功後先刪原始檔與音訊，再複製到下載資料夾 → 只要求 原始檔 + 音訊 + 64MB。
- 若儲存（複製）失敗，暫存 MP4 保留；按「繼續」時偵測到 temp_downloads/<id>.mp4 且無 .part，直接儲存不重下載。

## 我的收藏（v382+）
- FavoriteStore：filesDir/favorites.json，存 mediaId、貼文網址、作者、頭像、video/audio/fallback 串流網址、加入時間（新的在前）。
- 內建播放器右側最上方 ☆：加入 → 存到我的收藏，並在 X 按喜歡（若未喜歡）＋ 1.3 秒後按書籤（若未加入）；再按 → 只移出我的收藏，X 不動。
- 底部列與瀏覽器工具列多「我的收藏」。清單點一則直接用存下的串流播放（不經 X 網頁），上下滑依清單順序；頭像 → 在主分頁開作者主頁（openRequest → openMainPath）。
- 風險：X 若讓串流網址失效，舊收藏會顯示「無法播放」。

## 從 X 匯入書籤／喜歡到我的收藏（v383+）
- 設定 →「我的收藏」→ 匯入 X 書籤（/i/history）／匯入 X 喜歡（/i/history/likes）。
- 做法：在主分頁裝 X_IMPORT_HOOK_JS（只讀 fetch/XHR 的 /graphql/ 回應，排除 Home/TweetDetail/Search），SPA 導到清單，每秒捲 1.5 個螢幕；資料不再增加且到底 8 次 → 結束。
- 從 JSON 找 rest_id+legacy+core.user_results 的貼文，取 extended_entities.media 的 video_info：最高位元率 MP4（含聲音）為主、m3u8 為備用；mediaId=media.id_str（與內建播放器的 amplify_video/<id> 一致）。作者：user.core.screen_name / legacy.screen_name，頭像：avatar.image_url / profile_image_url_https。
- 8 輪仍攔不到任何回應（X 用了快取）→ 先導到 /home 再回清單一次。
- cdn.syndication.twimg.com 對敏感內容回 TweetTombstone，不能用。
- v385+: JS 掛勾 fetch/XHR 抓不到（實測一直 0 筆：X 啟動時就存好自己的 fetch 參照）。改為 shouldInterceptRequest 看到 /i/api/graphql/ 的 GET（排除 Home/TweetDetail 等），由 App 用相同 headers + CookieManager cookie 再送一次（單執行緒），在 Kotlin 解析 JSON 收集影片。記錄「匯入：看到 X 資料 <op>」與每次 +N，方便診斷。開始時先導到 /home 再回清單，強制 X 重新抓清單。
- v386+: 實測 BookmarkTimeline 有回應但解析 0 筆 → 解析改為「任何帶 video_info.variants 的物件，歸到最近的 rest_id 貼文」，作者從 core 底下找 screen_name / 頭像；第 1 頁 0 筆時記錄 JSON 特徵（rest_id/video_info/variants/mp4/m3u8 次數與片段）。
- 匯入改成背景：隱藏 WebView（放在 host 最底層）開清單，只為取得 X 自己的清單請求（op 含 Bookmark / Like），之後由 App 依 bottom cursor 自己翻頁（每頁間隔 0.7 秒），畫面不再捲動；上方半透明浮動字顯示進度。
- v387+: 隱藏 WebView 實測 40 秒都沒發出清單請求 → 改回用主分頁短暫開清單（/home → 清單）取得 X 的請求，取得後主分頁回到原頁；之後背景依 cursor 翻頁。15 秒沒取得會再開一次。每秒把新找到的影片存進我的收藏（邊匯邊出現）。
- v388+: SPA 進清單時 X 用快取顯示第一頁、不發請求（15 秒都等不到）。等待時每秒往下捲 2 個螢幕讓 X 請求下一頁；拿到請求後把 variables.cursor 拿掉，從第一頁開始自己翻。

## 我的收藏：預覽圖 + 匯入分頁診斷
- 收藏清單改為 3 欄影片預覽格（`FavoriteThumbs`）：優先用 X 的 `media_url_https` 海報（name=small），沒有就用 MediaMetadataRetriever 從 mp4 取 1 秒畫格；存 `cacheDir/fav_thumbs`。
- `Favorite.thumb` 新欄位；重新匯入會替舊項目補上預覽圖。
- 匯入分頁：游標也接受 `cursor_type`、cursor-bottom 底下任意 `value`、原始文字搜尋；找不到時記錄「沒有下一頁游標」與片段。
- 收藏清單右上角可切換 3 欄 / 單排（記在 favorites_ui.columns）。
- 手動加入（播放器 ☆）時從頁面 `video.poster` 取預覽圖（`FavoriteStore.setThumb`）。
- 移出我的收藏 → `XActions.unlikeAndUnbookmark`：直接 POST X GraphQL `UnfavoriteTweet`、`DeleteBookmark`（cookie＋ct0 csrf＋web bearer；queryId 由 `XActions.observe` 從 X 自己的請求學習，有預設值）。結果記在「收藏」記錄。
- 底部四顆導覽鈕移除；瀏覽頁工具列與浮動膠囊負責導覽，下載管理／設定按返回回瀏覽。
- 原生播放時膠囊多一顆 ☆（加入/移出我的收藏，`toggleNativeFavorite`）；播放器上 X 的喜歡/書籤/☆ 不再顯示。
- 原生播放器橫向時真全螢幕（`ImmersiveWhile`：隱藏工具列與系統列），我的收藏播放也一樣。
- 膠囊的愛心＝直接開「我的收藏」頁；加入/移出收藏改回播放器右側 ☆。
- 我的收藏頁只留標題（數量）與 3 欄/單排切換，說明文字移除。
- `AppTopBar` 共用工具列：瀏覽、我的收藏、下載管理、設定頁上方都固定顯示；非瀏覽頁的首頁/X 收藏/重新整理會切回瀏覽（重新整理用 `RELOAD_REQUEST`）。
- 浮動膠囊在每一頁都顯示（瀏覽頁不再限於有影片時；其他頁為下載管理＋我的收藏），位置共用同一組設定。
- 下載管理播放預設改用內建 My Player（`BUILT_IN_LOCAL`），上下滑依清單換下一部完成的影片；設定仍可選外部播放器。NativeXPlayer 對非 http 來源用 DefaultDataSource（不快取）。
- 預覽圖修正：手動加入時只取網址含該影片 media ID 的封面（檢視頁含相鄰卡片）；快取鍵＝mediaId＋封面網址雜湊（`fav_thumbs2`），移除後再加入不會沿用舊圖；封面 ID 不符的舊資料改用影片畫格。
- 我的收藏播放時，膠囊顯示下載鈕（`downloadFavorite`：mp4/主清單走 showDownload，分離音訊的 HLS 直接給選項）。
- 橫向時播放器右側 ☆ 上移並離開右邊緣（避開系統返回/主畫面鈕）。

## UI 重整＋流暢度（v401）
- 工具列 `AppTopBar` 改為圓形按鈕＋目前頁面底色高亮（`BarButton`）；各頁標題統一 `PageTitle`（名稱＋數量徽章）。
- 我的收藏格、下載清單加 `animateItem()`（刪除/新增有位移動畫）；預覽圖淡入，已快取的不閃。
- 下載清單每 0.9 秒的讀取改到 IO 執行緒，內容沒變不重組。
- `FavoriteStore.contains` 改為 HashSet O(1)；寫檔改背景單執行緒依序寫，記憶體清單為準。
- 設定文字更新（膠囊說明、內建播放器）。
- 加入/移出我的收藏移到膠囊：空心/實心愛心（加入時有彈跳動畫）；開「我的收藏」頁改用金色 Collections 圖示（工具列同）。我的收藏播放中，膠囊愛心＝移出並換下一部。播放器上不再有 ☆。
- 我的收藏：從播放器返回清單（含上下滑換片、去作者頁再回來）會捲到最後播放的那部（`FavoritesListMemory`）。

## X 風格黑色主題（v404）
- 色票：背景 #000000、面板 #16181C、分隔/邊框 #2F3336、主色藍 #1D9BF0、主要文字 #E7E9EA、次要文字 #71767B/#8B98A5、愛心粉 #F91880、刪除紅 #F4212E。系統列也改黑。
- 圖示改線條（Outlined）白色；工具列目前頁面為實心＋藍色淡底；膠囊邊框改灰、圖示白、下載鈕藍底白箭頭。
- App 圖示重畫：黑底、白色播放三角、藍色下載圓章（原創，不使用 X 標誌）。

## 流暢度/體驗（v405）
- 播放中螢幕保持常亮（`keepScreenOn` 跟著播放狀態）。
- `NativeResume`：本次使用中看過的影片，再回到它時從離開處繼續（<3 秒或快看完的不記）。
- `NativePrefetch`：我的收藏播放時，預先把上一部/下一部 mp4 的前 1.5MB 寫進播放快取，上下滑換片更快開始。
- 膠囊愛心按下有震動回饋。
- 設定新增「進度條粗細」（2–12 dp，預設 4，`x_native_timeline_thickness`），內建播放器的線條與拖曳圓點跟著變。
- 放大狀態下：左右兩側雙擊 ±10 秒、左右拖曳快轉、拖進度條都保持放大；只有中間雙擊才還原。
- 圖片下載（`XImageSaver`）：長按 X 貼文圖片 → 確認 → 以 name=orig 原尺寸存到 Pictures/myX；在 /status/…/photo/N 圖片檢視頁，膠囊下載鈕存畫面中央那張。
- 放大時：單指上下仍換上一部/下一部；移動放大畫面改用雙指。
- 下載畫質選單：已下載過的標「✓ 已下載過」，同一影片其他畫質下載過標「✓ 已下載過其他畫質（…）」，下載中的標「下載清單中（狀態）」。比對串流網址與 X 媒體 ID。

## 作者主頁的影片也用內建播放器（v411+）
- 回報：點進某人的頭像（主分頁的作者主頁）播影片，橫直向切換一陣子後按鈕錯亂。日誌顯示作者主頁點影片時是在**主分頁裡直接進 X 網頁播放頁**（不是檢視分頁），所以沒有內建播放器蓋住，轉向後 X 網頁的按鈕／我們的隱藏規則就亂掉。
- 修法：`X_VIEW_IN_TAB_SCRIPT` 的「點影片開檢視分頁」也涵蓋作者主頁（`/handle`、`/handle/media|with_replies|highlights`，排除 home/explore/search/i… 等保留路徑），改開檢視分頁 → 內建播放器；返回關掉分頁回到原本的作者主頁位置。
- 例外：在檢視分頁裡（從播放器點頭像進的作者頁）不攔截，維持原本「作者頁→影片」同一分頁＋返回堆疊。由 Kotlin 每次注入前設定 `window.__mydownloadInViewer`（`xViewInTabFlag`）。
- 外部連結封鎖仍只限原本的清單頁（作者主頁簡介連結不受影響）。
- 作者主頁「媒體」格狀縮圖不是 article，不會被攔截（仍走 X 網頁）。

## 穩定性／流暢度總檢查（v412+）
- **網頁程序被系統殺掉**（`onRenderProcessGone`）：以前沒處理，記憶體不足時整個 App 會一起關閉。現在丟掉死掉的 WebView，畫面上那頁以 `webRevision` 重建，其他分頁下次顯示時再建；內建播放器正在播的影片不受影響。log 標籤「網頁」。
- 播放器：網路瞬斷（ERROR_CODE_IO_NETWORK_*）自動重連最多 4 次、從斷點續播；仍失敗則點畫面中間重試。畫面出來後清掉錯誤字。App 在背景時不開播、不判定黑屏。滑到清單盡頭彈回後會繼續播（以前停在暫停）。
- 拖曳快轉（`NativeScrubber`）：手指移動中每 120ms 最多一次、跳到最近關鍵影格；放開再精準定位一次。以前每個觸控事件都 seek，畫面會凍住。
- 進度更新只重組控制列；`fraction` 不可再放回 `NativeXPlayer` 主體。
- 內建播放器蓋住網頁時（`covered`），底下網頁的掃描由每秒改每約 5 秒；**捲動位置記錄與靜音仍每秒**（位置過舊會跳回舊影片）。App 在背景時整個輪詢停止。
- 清單為了載入更多而喚醒的背景分頁，找到下一則後重新 `onPause`。
- 瀏覽紀錄已移除（沒有入口可看或清除）；升級時會刪掉舊資料。
- 我的收藏：寫檔前保留上一份 `favorites.json.bak`；主檔損壞時讀備份並另存 `.bad`（以前會當成空清單，下次儲存就全部蓋掉）。
- 收藏預覽圖改用 `limitedParallelism(3)`，捲走就取消（以前用 Semaphore 卡住共用 IO 執行緒）；圖片／頭像連線加逾時。下載清單預覽圖加記憶體快取。
- 下載：MP4 斷線自動續傳（連續無進展 5 次才失敗；空間不足等自家 `IOException` 不重試）；`stopSelf(lastStartId)` 避免剛加入的下載被上一個結束時一起停掉；下載中持有 WakeLock；系統拒絕前景服務時顯示原因而不當機；App 被殺後殘留的「下載中」在下次啟動改為「已暫停」。
- 診斷記錄新增「當機」（完整堆疊）與「啟動 上次結束 原因」（Android 11+，ApplicationExitInfo 的 reason 代碼：3=記憶體不足、4=程式錯誤、6=ANR）。
- `configChanges` 加 keyboard／navigation／density，避免接藍牙鍵盤或改顯示大小時重建畫面。

## 作者頁：圖片被當成影片、返回沒回到原位（v413+）
- 原因：檢視分頁裡只有作者頁本身會讓出畫面，從作者頁點開的圖片（`/photo/N` 或同樣是 `/mediaviewer`）和貼文頁都被內建播放器蓋住；返回又一律用返回堆疊 `loadUrl`（重載＝回頂端），圖片／貼文頁甚至直接跳回最早那支影片。
- `TabViewState.webMode`：檢視分頁正在「當網頁瀏覽」（作者頁與從它點開的頁面）時為 true，播放器不覆蓋、不解析來源。進 `/mediaviewer`、`/video/N` 時由 `decideViewer` 看畫面中央是大影片還是大圖片：影片→播放器，圖片→留在網頁；約 5 秒都判斷不出來就顯示網頁。
- 作者頁時間軸的影片在檢視分頁裡也改成**另開檢視分頁**（移除 `__mydownloadInViewer` 例外），作者頁完全不動，返回即原位。
- `returnStack` 只記「影片→作者頁」與當時的歷史索引 `ReturnPoint.historyIndex`；比它新的頁面用 WebView 自己的歷史返回（沿用還原捲動位置），退到作者頁再按才 `loadUrl` 回影片。
- 同一則貼文有影片又有圖片時，點圖片格不再開影片（`pictureAt`；影片封面也可能是 `/media/` 圖，所以要看同一格有沒有播放器／播放鈕）。
- 用 `/mediaviewer` 顯示的圖片，膠囊下載鈕存圖片。

## 點 A 播出 B：影片 ID 判斷（v414+）
- 實例：同一則貼文點兩次，第一次播出 X 預載的下一支。原因：`/mediaviewer` 沒有封面時用「最近下載片段最多的影片 ID」猜，會猜到預載的影片。
- 清單／作者頁點擊當下由 `X_CLIP_ID_JS` 從貼文封面取影片 ID，經 `mydownloadviewer://open?u=…&v=<影片ID>` 傳到 `TabViewState.expectedClips`（貼文 ID→影片 ID）；書籤／喜歡清單上下滑（`xListNeighborScript` 的 `v`）也一樣。播放器優先用它。
- 點到的影片 X 一直沒載入時（例如同一則的第二支）：3.5 秒後接受畫面上「確定」的 ID，8 秒後才接受推測。
- 掃描順序：video 封面 → 直接網址 → `componentId`（唯讀 X 播放器元件資料，往上找到只含一支影片的那層）→ 疊在影片上的縮圖 → 最近片段（推測，`mediaIdSure=false`）。
- 影片 ID 比貼文 ID 新＝一定是別支（ID 隨時間遞增），一律排除。
- 內建播放器的下載改用正在播放那支的 ID。點引用貼文裡的影片，有連結時開引用的那則。
- 診斷：「來源 影片ID=… 依據=點擊／畫面／推測」；錯片時先看依據。

## 從作者頁播放，上下滑只看該作者的影片（v415+）
- 原因：從作者頁點影片是另開分頁直接載入 `/mediaviewer`，X 不知道來自哪個作者頁，下面接的就是推薦影片；我們又只有書籤／喜歡才依清單走。
- `followsList(tab)`：父分頁是書籤／喜歡或作者頁時，上下滑走 `stepListVideo`（依底下那頁的順序）；首頁仍走 `stepXFeed`（X 推薦）。在檢視分頁裡又進了別的作者頁（`returnStack` 非空）則不依清單。
- `xListNeighborScript` 的 `profileStep`：只取該作者自己的影片，略過轉貼、廣告、純圖片（「查看媒體」按鈕圖片也有，不能當影片）、引用貼文裡的影片。`window.__mdWalk` 記住看過的貼文，因為 X 會移除離畫面太遠的貼文；目前那則已不在 DOM 時，用貼文 ID（時間順序）接續。最多往下找 25 次，連續 5 次到底沒新內容＝沒有更多。
- `pollNativeStream`：等清單載入的時間不再算進「沒有可播影片就跳過」；新的滑動會停掉舊的搜尋（`pollRun`）。

## 下載檔名前面多了「取消」＋作者名（v416+）
- 原因：`mediaviewerText()` 讀整張卡片的文字，只排除連到作者的連結；X 現在把作者名顯示成一般文字，另有隱藏的「取消」字樣，都被當成內文。
- 現在排除：介面字樣（取消／追蹤／關閉…，整段完全相同才算）、作者名（取自連到作者的連結）、頭像右側同一列的文字、作者 @帳號以及它之前的所有文字。內文中提到別人的 @帳號保留。
- 沒有內文時檔名用 `X影片_<貼文ID>`。診斷：「偵測」記錄多了 `標題=`。

## 點影片立即播放與穩定性檢查（v417+）
- `startKnownClip`：點擊時已知影片 ID，且清單（父分頁 `mediaSources`）因為自動預覽已抓過它的播放清單 → 立刻開播，不等 `/mediaviewer` 載入。抓過的網址會複製到檢視分頁，下載才找得到。只有無聲的單一畫質時不採用。log「依據=清單已載入」。上下滑（書籤／喜歡／作者頁）也適用。
- 因此播放時 X 頁面可能還沒好：首頁推薦滑動遇到 `novideo` 每 0.5 秒重試（最多 12 次）；喜歡／書籤按鈕找不到會重試；下載先等頁面內文（最多 3 秒），等不到才用貼文 ID 當檔名；頁面 5 秒後仍沒有影片 → 重載一次（不影響播放）。
- `X_VIEWER_SILENCE_SCRIPT`：播放器底下的 `/mediaviewer` 影片一播就靜音，避免雙重聲音。
- 加入收藏改為 `onlyTurnOn`：按之前重新確認 X 目前狀態，已喜歡／已書籤就不按（以前剛換片時用到上一支的狀態，可能反而取消）。
- 同一則貼文只是網址改寫時沿用播放；兩則貼文共用同一支影片時不再一直轉圈（以前會被當成「上一支」擋掉）。
- WebView 上限 4 個時，先回收不在返回路徑上的，其次中間的檢視分頁，主分頁（清單位置）最後。
- `viewerNoVideoFallback` 在瀏覽作者頁／圖片時不動作。

## 換片加速：預先查好下一支（v418+）
- 範圍：書籤／喜歡／作者頁打開的檢視分頁（`followsList`）。首頁推薦仍由 X 頁面自己預載。
- `prepareNextClip`：目前影片開播 1.2 秒後，用 `xListNeighborScript(peek=true)` 只看不捲（返回位置不能動）找出滑動方向的下一則；X 還沒畫出下一則時，把清單在播放器後面喚醒 1.5 秒再看一次。
- `XClipLookup`：從檢視頁自己的 `/graphql/` GET 請求學範本（variables 裡值等於目前貼文 ID 的那個欄位，不綁定操作名稱），換成下一則 ID 重送一次，解析出影片網址與作者頭像。回 429 暫停 15 分鐘，其他錯誤 3 分鐘；失敗就走原本等頁面載入的方式。
- 滑動後 `startKnownClip` 直接開播（依據=預先查好），X 頁面在後面載入。看過的影片也會記住，滑回去一樣直接開播。
- 查到是純圖片的貼文會記住，上下滑直接略過，不用等 5 秒自動跳過。
- 仍用 m3u8 主清單（畫質自動調整），MP4 當備用；`/pl/s` 字幕主清單沒有畫面 → 有 MP4 就用 MP4。
- 診斷：log 標籤「換片」：取得查詢範本／預先查好／HTTP 錯誤。

## 按下載沒反應（v419+）
- v417 起影片比 X 頁面早開播，按下載會先等頁面內文（檔名用，最多 3 秒），期間畫面沒反應。現在按下立刻開選單顯示進度（`onPreparingDownload`），9 秒沒結果就顯示原因。
- `MediaCandidateResolver.inspect`：來源改為同時檢查（最多 5 個），單一逾時 8 秒，連線問題清連線池後重試一次，整體約 14 秒後不再開新的檢查；全部連不上時直接列出已抓到、確定有聲音的來源（標示「連線不穩，未先檢查」）。
- OkHttp 加 `pingInterval(8s)`：Wi-Fi／行動網路切換後，壞掉的 HTTP/2 連線會被發現，不再一直等。
- 來源取前 14 個並以主清單、MP4、音訊優先（以前只取最近 10 個，主清單和音訊可能被切掉）；預先查好的 MP4 也列入。
- 選單會顯示失敗原因；診斷：「下載 選單：來源=… 可選=… 耗時=… 失敗：…」。

## 忽然變成 X 自己的播放器、收藏愛心不見（v420+）
- 內建播放器以前只蓋「檢視分頁」。下列情況會看到 X 自己的 `/mediaviewer`（X 的 ×、頭像、喜歡數，膠囊沒有愛心）：
  1. 點擊沒被清單腳本攔到（按超過 350ms、從作者「媒體」格子點開），X 在主分頁開了自己的檢視器。
  2. 檢視分頁內 `decideViewer` 5 秒內認不出影片（網路慢）後就一直留在網頁模式。
- `nativeHere(tab)`：檢視分頁，或主分頁位在 `/mediaviewer` 且確認是影片 → 內建播放器覆蓋。主分頁先保留 X 頁面，`decideViewer` 看到影片才切換；離開 `/mediaviewer` 就清掉。主分頁的返回仍走 `goBackPreservingScroll`，上下滑走 `stepXFeed`（X 自己的順序）。
- `decideViewer`：5 秒後仍每秒再看一次（約 65 秒），認出影片就切回內建播放器；播放器容器（videoPlayer／videoComponent）也算影片，避免封面圖被當成圖片。
- 清單點影片的按壓上限 350 → 500ms。
- 診斷：「這是影片，改用內建播放器」。

## 「上次看到」標示（v421+）
- X 清單（喜歡／書籤／歷史／首頁／作者主頁）：`xSeenMarkScript(postId)` 給最後播放的貼文加藍色粗框、左側藍條和藍底（`article[data-md-seen]`）。X 捲動時會重建貼文，由 MutationObserver（200ms 節流）補回；單篇貼文頁不標。
- `lastSeenPost` 由播放頁的每秒檢查與 `closeViewerTab` 更新，上下滑過的也算，標的是最後那支。圖片不算。
- 我的收藏、下載管理：`lastSeenFrame` 藍框（v422 起不加文字標籤，使用者要求）。播下一支前一直保留；重開 App 後清除。

## 縮圖是黑的（v423+）
- `BrightFrame`：畫面平均亮度 < 26 且看得見的部分 < 8% 視為黑屏（片頭小 logo 也算黑）。依序看 1 秒、10/25/45/65/85%，取第一張看得清楚的，都暗就取最亮的。
- 下載管理：直接從本機檔案找。我的收藏：X 封面黑時從 mp4 找；只有 HLS 時抓最低畫質的一小段（15/40/70% 位置，init＋單一片段）解一張。
- 已存成黑圖的舊縮圖下次顯示時會重找；確定整支都暗的記 `.dark`，不再重找。
- X 網頁清單的封面是 X 提供的圖片，不處理。

## APK 瘦身、點通知（v426+）
- release 開啟 R8（`isMinifyEnabled`、`isShrinkResources`），49.7MB → 約 5MB；原本多半是沒用到的圖示庫。規則在 `app/proguard-rules.pro`：不改名稱（診斷記錄、當機堆疊仍可讀）。debug 不縮減，所以只有 release 壞掉時先懷疑這裡；新增靠名稱找類別的程式要加 keep。
- 通知點擊：`MainActivity.downloadsIntent`。下載中 → 下載管理；下載完成 → 直接播放該影片，檔案不在就只開下載管理。用 `SINGLE_TOP｜CLEAR_TOP` 回到已開啟的畫面，分頁不會重載；由 `RootScreen` 的 `notificationTap` 處理一次。
- 離開瀏覽器時會關閉網頁的 HTML5 全螢幕（獨立視窗，否則會蓋住下載管理）。

## 維護（v427+）
- 腳本從 `MultiTabBrowser.kt` 搬到各 `*Scripts.kt`，內容沒改（搬移前後 APK 內的長字串逐字相同）。`MultiTabBrowser()` 本體仍是一個大函式，狀態互相牽連，要拆需先能在實機上驗證 X 頁面。
- 移除沒有入口的程式：`SiteBrowser`、網址輸入、13 個沒人讀的 X 顯示設定、恆為 true 的 `useNativePlayer`。找死碼可看 release 建置產生的 `app/build/outputs/mapping/release/usage.txt`。
- PR 會跑 `.github/workflows/android-check.yml`：單元測試＋R8 release 建置，用臨時金鑰，不發佈。

## 觀看書籤：從某位作者的某一部接著看

- `WatchBookmarks`（`watch_bookmarks.json`，與我的收藏共用 `ClipStore`）：每位作者一個，再加就是移動。清單在「我的收藏」頁的第二個分頁。
- `resumeBookmark`：主分頁開作者頁，檢視分頁用存下的串流立刻播放；同時 `seekTick` 每 350ms 執行 `xListSeekScript`，把底下的作者頁往下捲到那則貼文。
- 找到前的上下滑先記著（`pendingDir`），找到後才換片。
- 貼文已刪除時，靠貼文 ID 的時間順序停在原本的位置；要連續 4 則較舊才算，因為 X 會把討論串的舊開頭放在新回覆上面。置頂貼文不列入判斷。
- 清單被系統清掉（記憶體不足，記錄「網頁程序被系統結束」）：以前內建播放器繼續播，但上下滑沒反應也沒提示。現在 `recoverList` 重新載入底下的清單，用同一套定位找回目前這部的位置；書籤／喜歡清單沒有時間順序，只認貼文本身。
- 定位進行中按返回回到清單時，手指一碰清單就停止定位（`setOnTouchListener`）；定位在背景繼續（`BackgroundSeek.kt`）：X 的頁面不畫就不載入下一頁，所以把清單 WebView 移到看不見的虛擬螢幕（`HiddenScreen`），App 不在前景時由 `SeekService`（通知＋WakeLock）保持執行；找到後的換片和提示等使用者回來才做。清單被系統清掉的找回（`recovery`）、或系統不允許時，仍暫停到回來。影片播放中不顯示定位提示，上下滑需要等時才顯示。
- 繼續上次觀看：`LastWatched` 記住目前這部和它的清單，使用者自己關掉播放器就清除，所以啟動時還在＝App 在播放中被結束。首頁的影片不記（沒有固定順序）。
- 播放時間：播放器每 15 秒、切到背景和換片時回報（`onPosition`），寫進 `LastWatched` 和觀看書籤的 `position`；以串流網址比對，不會記到別部影片上。
- 沒找到位置時不換片（`endSeek` 的 `located`）：按「停止」、太遠或斷網停止後記在 `lostSeek`，下次上下滑從停下的地方接著找。沒有網路時不計次、不判定到底（`isOnline`，最多等 10 分鐘）；X 顯示「重試」時代按，載入圈還在時多等。
- `xListNeighborScript` 目前這則不在頁面上時，整次搜尋都依時間順序（`W.byTime`），並略過較新貼文上方的舊貼文（討論串開頭、轉貼）；以前只有第一次檢查時間，之後會跳到頁首較新的影片。

## 從作者主頁返回後上下滑沒反應（v438+）
- 返回是 `loadUrl` 冷載入播放頁，內建播放器先播，底下的 X 頁面可能要十幾秒才有影片卡片。原本第 5 秒的空白檢查會再 `reload()`，等於從頭載入；滑動只等 6 秒，連滑又各自重試。
- `viewerNoVideoFallback`：已在播放時，頁面還在載入或載完不到 15 秒就再等（每 2 秒看一次），不重載。
- `stepXFeed`：頁面沒有影片（`novideo`）或下一張卡片還沒出現（`end`）時每 0.5 秒再試，最多 40 次；`TabViewState.feedRun` 讓同時只有最後一次滑動在等，頁面好了只前進一部。等超過 1 秒會提示。

## 等待、位置還原、備份（v439+）
- `pollNativeStream`：約 2.7 秒（清單 5 秒）沒有串流時，用 `X_VIEWER_KIND_SCRIPT` 看卡片內容：圖片馬上跳過、影片再等約 10 秒、還沒畫出來再等約 6 秒。沒有網路時不跳過。滑動還在等頁面（`feedWaits`）時不計時。
- `stepXFeed`：等 20 秒後，頁面還在載入（`novideo:loading`）就等到 50 秒；一直是空的則 `reload()` 一次再等，仍失敗才提示。點一下畫面或拖進度＝留在這部（`stayOnClip`）。
- `X_ANCHOR_SCRIPT`：每個 X 頁面記住畫面最上方的貼文和它的高度，返回（同一份文件）時捲到同一則貼文，找不到就在附近找；X 返回後會重新量貼文高度，所以只記像素會偏掉。`popstate` 後暫停記錄 4.5 秒，手指一碰就停止還原。頁面重新載入過時沒有記錄，仍用原本的像素還原（`restoreByOffset`）。
- `ListBackup`：收藏和觀看書籤匯出／匯入 JSON，匯入只補缺少的。
- 診斷記錄：版面資料只在結構改變（忽略數字）或滿 10 分鐘時記，內建播放器蓋住時不記；重複的點擊記錄合併。

## v440+
- `X_ANCHOR_SCRIPT`：返回後先等舊頁面換掉（畫面上過半是那一頁看過的、或那位作者的貼文，就算還是舊頁；最多等 12 秒）才開始找，找的時間 3.6 秒從那時起算；App 端看 `__mdAnchor.busy` 決定何時恢復記錄位置。
- 點一下取消換片：清單往下找（`stepListVideo`，與首頁共用 `feedRun`／`feedWaits`）和找書籤位置時記著的換片（`pendingDir`）也適用。
- `TabViewState.problem`：找不到影片來源時停止轉圈並說明，點一下 `retryClip` 重新載入。
- 播放器：還在緩衝時顯示「網路較慢，載入中」而不是「沒有畫面」；斷網重試 4 次後改等網路恢復自動接著播（`waitForNetwork`，只在畫面上時）。
- 靜音：`DownloadSettings.playerMuted`，靜音時不取用音訊焦點（其他 App 的聲音照放）。
- `onStay` 回傳 true＝這一下是取消換片，不再當成暫停。沒有網路時 `retryClip` 不重新載入（會把載好的頁面換成錯誤頁）。
- `watchPostPage`：慢網路時網址可能很久才換成貼文頁，所以一直看到真的在貼文頁待滿 20 秒才說載不到（整體上限 90 秒）。
- `resolveNativeStream`：頁面忙碌時多個查詢會同時回來，只認第一個（否則外部播放器會連開）。
- `networkRetryMs`：顯示有網路卻連不出去時 4、8、16、30 秒…再試；真的斷網則一恢復就接著播。
- 播到一半卡住超過 1 秒顯示轉圈（`needsData`）；重試次數只在「出錯後真的播得動、且過了一分鐘」才歸零（`recovered`），不看距離上次錯誤多久（沒回應的連線一次失敗就要半分鐘以上）。
- 沒有網路時點開的影片（`CLIP_NO_NETWORK`）在網路恢復後自動 `retryClip`；控制列的播放鍵和時間軸也會先取消等待中的換片。
