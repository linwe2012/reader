# Go Terminology Dictionary Guide & Pack Specification

This document describes:
1. The **custom dictionary pack format** (`.json` / `.json.gz`, plus optional YAML authoring workflow).
2. The **runtime architecture & caching layer** in Reader.
3. A **complete Go terminology checklist** (75+ essential terms in EN / ZH / JA) so another agent can populate the rest of the pack systematically.

---

## 1. Why `.json.gz` (with optional YAML authoring)?

| Concern | `.yaml.gz` on Android | `.json.gz` on Android |
| --- | --- | --- |
| Extra runtime dependency | Requires SnakeYAML / kaml (~300+ KB, R8 rules) | **Zero** — uses built-in `org.json` + `GZIPInputStream` |
| Parse speed on phone | Slower (indentation + type resolution) | Very fast |
| Human readability | Slightly nicer for hand-editing | Clean JSON in `docs/dictionaries/`, or author in YAML and compile with `scripts/pack_dictionary.py` |
| APK / download size | Small when gzipped | **Tiny** (~1.5 KB for 5 entries; ~15–25 KB for 80 entries) |

The runtime parser (`DictionaryPackParser`) auto-detects GZIP magic bytes (`0x1F 0x8B`), so both plain `.json` and compressed `.json.gz` packs work identically.

---

## 2. Pack Schema (`schemaVersion: 1`)

```json
{
  "schemaVersion": 1,
  "packId": "builtin-go",
  "name": { "en": "Go Terminology", "zh": "围棋术语词典", "ja": "囲碁用語辞典" },
  "domain": "go",
  "priority": 100,
  "entries": [
    {
      "id": "snapback",
      "title": { "en": "Snapback", "zh": "倒扑", "ja": "ウッテガエシ" },
      "reading": "dàopū · uttegaeshi",
      "category": "Tactics",
      "aliases": ["snapback", "snap back", "倒扑", "倒撲", "ウッテガエシ", "uttegaeshi"],
      "summary": {
        "en": "...",
        "zh": "...",
        "ja": "..."
      },
      "visual": { ... }
    }
  ]
}
```

### Supported `visual` types

1. **`go_board`** — Recommended for Go terminology.
   - Cropped square viewport (`boardSize`: `5`–`9` recommended so stones stay crisp inside popups).
   - Zero-indexed `[x, y]` coordinates (`x` grows right, `y` grows down).
   - `initialBlack`, `initialWhite`: initial stone lists.
   - `initialMarkers`, `step.markers`: `liberty`, `danger`, `forbidden_ko`, `triangle`, `circle`.
   - `steps`: `{ "color": "B"|"W", "x": int, "y": int, "note": LocalizedText, "markers": [...] }`.
   - Captures are computed **automatically** by `GoBoardEngine` (no manual capture list needed, and illegal moves are rejected at build & test time).
   - Renders with theme-aware matte wood & stones, spring stone drop, capture fade-out, move numbers toggle, Play/Pause/Prev/Next/Replay controls.

2. **`svg_frames`** — Generic animation format for non-Go packs (or rare Go diagrams like board-size comparisons).
   ```json
   {
     "type": "svg_frames",
     "width": 240,
     "height": 240,
     "frames": [
       { "svg": "<svg viewBox=\"0 0 240 240\">...</svg>", "durationMs": 1200, "note": { "en": "..." } }
     ]
   }
   ```
   *(Parsed and cached today by `DictionaryPackParser`; SVG frame rasterizer can be plugged into `DictionaryEntryCard` later without changing the pack schema.)*

3. **`none`** — Pure text entry (for abstract concepts like *aji*, *sente*, *tenuki*, *moyo*).

---

## 3. Build & Validate Command

```sh
python3 scripts/pack_dictionary.py \
  docs/dictionaries/go_dictionary.json \
  feature/reader/src/main/res/raw/go_dictionary.json.gz
```

The script validates:
- `schemaVersion == 1`, unique entry `id`s, unique case-insensitive `aliases`
- Go board bounds, overlapping/duplicate stones, zero-liberty initial groups
- Every step's legality (occupied / suicide checks + automatic capture simulation)
- Valid marker types and coordinates
- Deterministic gzip compression (`mtime=0`)

If you prefer authoring in YAML, pass a `.yaml`/`.yml` file (requires `pyyaml`); output is always `.json.gz`.

---

## 4. Runtime Integration (for the lookup UI agent)

Files added by this foundation:
- `core/model/.../CustomDictionary.kt` — `DictionaryPack`, `DictionaryEntry`, `DictionaryVisual`, `CustomDictionaryRegistry` (thread-safe background loader, O(1) exact alias hash index, longest-alias substring matcher, LRU Go simulation cache).
- `core/model/.../GoBoardEngine.kt` — Pure Go rules engine (liberties, captures, legality, snapshot simulation).
- `feature/reader/.../lookup/custom/DictionaryPackParser.kt` — `.json` / `.json.gz` parser with magic-byte detection.
- `feature/reader/.../lookup/custom/CustomDictionaryStore.kt` — App singleton loading `R.raw.go_dictionary` on `Dispatchers.IO`.
- `feature/reader/.../lookup/custom/DictionaryEntryCard.kt` — Self-contained Compose card + `AnimatedGoBoard` canvas.

Drop into `TextLookupDialog` (3 lines):
```kotlin
LaunchedEffect(Unit) { CustomDictionaryStore.preload(context) }
val customMatch = remember(query, registryState.isLoaded) { CustomDictionaryStore.lookup(query) }
customMatch?.let { DictionaryEntryCard(match = it, languageTag = appLanguageTag) }
```

---

## 5. Complete Go Terminology Checklist

Status: ✅ implemented in `docs/dictionaries/go_dictionary.json` · ⬜ ready for next agent

### A. Fundamentals (基础规则)
| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ⬜ | `liberty` | Liberty | 气 | ダメ | `go_board` (5×5) |
| ⬜ | `capture` | Capture | 提子 | 取り | `go_board` (5×5) |
| ✅ | `atari` | Atari | 打吃 | アタリ | `go_board` (5×5) |
| ✅ | `ko` | Ko | 劫 | コウ | `go_board` (6×6) |
| ⬜ | `suicide` | Suicide (Self-capture) | 自杀手 / 禁入点 | 自殺手 | `go_board` (5×5) |
| ⬜ | `eye` | Eye | 眼 | 眼 | `go_board` (5×5) |
| ⬜ | `komi` | Komi | 贴目 | コミ | `none` |
| ⬜ | `handicap` | Handicap | 让子 | 置き碁 | `svg_frames` or `go_board` |
| ⬜ | `star_point` | Star point (Hoshi) | 星位 | 星 | `go_board` |
| ⬜ | `dame` | Neutral point (Dame) | 单官 | ダメ | `go_board` |
| ⬜ | `territory` | Territory | 目 / 地 | 地 | `go_board` |
| ⬜ | `influence` | Influence (Thickness) | 厚势 / 外势 | 厚み / 外勢 | `none` |

### B. Capture & Tactics (吃子与手筋)
| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ✅ | `snapback` | Snapback | 倒扑 | ウッテガエシ | `go_board` (6×6) |
| ✅ | `ladder` | Ladder | 征子 | シチョウ | `go_board` (7×7) |
| ⬜ | `ladder_breaker` | Ladder breaker | 引征 | シチョウアタリ | `go_board` (9×9) |
| ⬜ | `net` | Net (Geta) | 枷吃 | ゲタ | `go_board` (7×7) |
| ⬜ | `double_atari` | Double atari | 双打吃 | 両アタリ | `go_board` (6×6) |
| ⬜ | `throw_in` | Throw-in | 扑 | ホウリコミ | `go_board` (6×6) |
| ⬜ | `squeeze` | Squeeze | 滚打包收 | シボリ | `go_board` (6×6) |
| ⬜ | `connect_and_die` | Shortage of liberties (Oitoshi) | 接不归 | 追い落とし | `go_board` (6×6) |
| ⬜ | `loose_ladder` | Loose ladder | 缓征 | ユルミシチョウ | `go_board` (9×9) |
| ⬜ | `crane_nest` | Crane's nest | 鹤巢 / 金鸡独立 | ツルの巣ごもり | `go_board` (7×7) |
| ⬜ | `under_the_stones` | Under the stones | 乌龟不出头 / 石下 | 石の下 | `go_board` (7×7) |
| ⬜ | `capturing_race` | Capturing race (Semeai) | 对杀 | 攻め合い | `go_board` (7×7) |
| ⬜ | `tesuji` | Tesuji (Tactical stroke) | 手筋 | 手筋 | `go_board` |
| ⬜ | `double_ko` | Double ko | 双劫 | 両コウ | `go_board` (7×7) |
| ⬜ | `triple_ko` | Triple ko | 三劫循环 | 三コウ | `go_board` (7×7) |
| ⬜ | `ko_threat` | Ko threat | 劫材 | コウ材 | `none` |
| ⬜ | `eternal_life` | Eternal life (Chōsei) | 长生 | 長生 | `go_board` (7×7) |
| ⬜ | `golden_chicken` | Golden chicken standing on one leg | 金鸡独立 | 金鶏独立 | `go_board` (6×6) |
| ⬜ | `sacrifice` | Sacrifice | 弃子 | 捨て石 | `go_board` |

### C. Life & Death (死活 / Tsumego)
| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ✅ | `seki` | Seki (Mutual life) | 双活 | セキ | `go_board` (5×5) |
| ⬜ | `two_eyes` | Two eyes | 两眼活棋 | 二眼 | `go_board` (6×6) |
| ⬜ | `false_eye` | False eye | 假眼 | 欠け眼 | `go_board` (6×6) |
| ⬜ | `straight_three` | Straight three | 直三 | 三目中手 | `go_board` (6×6) |
| ⬜ | `bent_three` | Bent three | 曲三 | 曲がり三目 | `go_board` (6×6) |
| ⬜ | `straight_four` | Straight four | 直四 | 直四 | `go_board` (6×6) |
| ⬜ | `bent_four_in_corner` | Bent four in the corner | 盘角曲四 | 隅のマガリ四目 | `go_board` (6×6) |
| ⬜ | `bulky_five` | Bulky five | 刀把五 | カサ五目 | `go_board` (6×6) |
| ⬜ | `rabbity_six` | Rabbity six | 梅花六 / 葡萄六 | 丁四 / 花六 | `go_board` (6×6) |
| ⬜ | `two_headed_dragon` | Two-headed dragon | 双头龙 | 双頭竜 | `go_board` |
| ⬜ | `vital_point` | Vital point | 要点 | 急所 | `go_board` |
| ⬜ | `carpenter_square` | Carpenter's square | 大猪嘴 | 大ゲイマ型死活 | `go_board` (7×7) |
| ⬜ | `l_group` | L-group | 小猪嘴 | 隅のL字 | `go_board` (7×7) |
| ⬜ | `nakade` | Nakade (Eye-filling shape) | 点杀 / 中手 | 中手 | `go_board` (6×6) |
| ⬜ | `tsumego` | Tsumego (Life & death problem) | 死活题 | 詰碁 | `none` |

### D. Shapes & Basic Moves (棋形与着法)
| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ⬜ | `tigers_mouth` | Tiger's mouth | 虎口 | カケツギ | `go_board` (5×5) |
| ⬜ | `connection` | Solid connection | 粘 / 接 | ツギ | `go_board` (5×5) |
| ⬜ | `hanging_connection` | Hanging connection | 挂粘 / 虎接 | カケツギ | `go_board` (5×5) |
| ⬜ | `cut` | Cut | 断 | キリ | `go_board` (5×5) |
| ⬜ | `crosscut` | Crosscut | 扭十字 | 切り違い | `go_board` (5×5) |
| ⬜ | `hane` | Hane | 扳 | ハネ | `go_board` (5×5) |
| ⬜ | `double_hane` | Double hane | 连扳 | 二段バネ | `go_board` (6×6) |
| ⬜ | `wedge` | Wedge | 挤 / 挖 | ワリコミ | `go_board` (5×5) |
| ⬜ | `clamp` | Clamp | 夹 | ハサミツケ | `go_board` (6×6) |
| ⬜ | `peep` | Peep | 刺 | ノゾキ | `go_board` (5×5) |
| ⬜ | `bamboo_joint` | Bamboo joint | 竹节 | タケフ | `go_board` (6×6) |
| ⬜ | `empty_triangle` | Empty triangle | 空三角 | アキ三角 | `go_board` (5×5) |
| ⬜ | `dango` | Dumpling shape | 愚形 / 凝形 | 団子 | `go_board` (6×6) |
| ⬜ | `ponnuki` | Ponnuki (Diamond capture) | 拔花 / 开花 | ポン抜き | `go_board` (5×5) |
| ⬜ | `extend` | Extend (Nobi) | 长 | ノビ | `go_board` (5×5) |
| ⬜ | `push` | Push (Oshi) | 压 / 冲 | オシ | `go_board` (5×5) |
| ⬜ | `block` | Block (Osae) | 挡 | オサエ | `go_board` (5×5) |
| ⬜ | `attachment` | Attachment (Tsuke) | 靠 / 贴 | ツケ | `go_board` (5×5) |
| ⬜ | `diagonal` | Diagonal move (Kosumi) | 尖 | コスミ | `go_board` (5×5) |
| ⬜ | `one_space_jump` | One-space jump | 跳 | 一間トビ | `go_board` (5×5) |
| ⬜ | `two_space_jump` | Two-space jump | 大跳 | 二間トビ | `go_board` (6×6) |
| ⬜ | `knights_move` | Knight's move (Keima) | 飞 / 小飞 | ケイマ | `go_board` (6×6) |
| ⬜ | `large_knights_move` | Large knight's move | 大飞 | 大ゲイマ | `go_board` (6×6) |
| ⬜ | `pincer` | Pincer | 夹攻 | ハサミ | `go_board` (7×7) |
| ⬜ | `shoulder_hit` | Shoulder hit | 镇 / 靠肩 | 肩ツキ | `go_board` (6×6) |
| ⬜ | `cap` | Cap | 罩 / 镇头 | ボウシ | `go_board` (6×6) |
| ⬜ | `descent` | Descent (Sagari) | 立 | サガリ | `go_board` (5×5) |
| ⬜ | `crawl` | Crawl | 爬 | ハウ | `go_board` (6×6) |
| ⬜ | `monkey_jump` | Monkey jump | 猴跳 | サルスベリ | `go_board` (7×7) |

### E. Opening, Strategy & Endgame (布局、中盘与官子)
| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ⬜ | `fuseki` | Fuseki (Opening) | 布局 | 布石 | `none` or `svg_frames` |
| ⬜ | `joseki` | Joseki (Corner pattern) | 定式 | 定石 | `go_board` (9×9) |
| ⬜ | `approach` | Approach (Kakari) | 挂角 | カカリ | `go_board` (7×7) |
| ⬜ | `enclosure` | Corner enclosure (Shimari) | 守角 | シマリ | `go_board` (7×7) |
| ⬜ | `invasion` | Invasion | 打入 | 打ち込み | `go_board` (9×9) |
| ⬜ | `reduction` | Reduction | 侵消 | 消し | `none` |
| ⬜ | `moyo` | Moyo (Framework) | 模样 | 模様 | `svg_frames` or `none` |
| ⬜ | `sente` | Sente (Initiative) | 先手 | 先手 | `none` |
| ⬜ | `gote` | Gote | 后手 | 後手 | `none` |
| ⬜ | `tenuki` | Tenuki (Play elsewhere) | 脱先 | 手抜き | `none` |
| ⬜ | `aji` | Aji (Latent potential) | 味道 | 味 | `none` |
| ⬜ | `sabaki` | Sabaki (Light shape) | 腾挪 | サバキ | `none` |
| ⬜ | `yose` | Yose (Endgame) | 官子 | ヨセ | `go_board` (6×6) |
| ⬜ | `probe` | Probe (Yosu-miru) | 试应手 | 様子見 | `none` |
| ⬜ | `forcing_move` | Forcing move (Kikashi) | 利手 / 交换 | キカシ | `none` |
| ⬜ | `overplay` | Overplay | 无理手 | 無理手 | `none` |
| ⬜ | `blunder` | Blunder | 恶手 / 勺子 | 悪手 | `none` |
| ⬜ | `myoshu` | Brilliant move (Myōshu) | 妙手 | 妙手 | `none` |
| ⬜ | `three_three` | 3-3 invasion (San-san) | 点三三 | 三々入り | `go_board` (7×7) |
| ⬜ | `double_approach` | Double approach | 双挂 | 両ガカリ | `go_board` (7×7) |
| ⬜ | `haengma` | Shape flow (Haengma) | 行棋 / 步调 | 打ち回し | `none` |
| ⬜ | `winrate` | Win rate (AI) | 胜率 | 勝率 | `none` |
| ⬜ | `score_lead` | Score lead (AI) | 目差 | 目差 | `none` |
