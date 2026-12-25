# Go Terminology Dictionary Guide & Pack Specification

Edit [go_dictionary.json](go_dictionary.json) and regenerate the bundled asset using section 3. The starter pack has eight entries. Seven use the native board, and one is text only. The checklist is a working backlog. An unchecked translation is a candidate for review.

## Handoff for the next contributor

Start with a small batch of related concepts. For a beginner, the most useful next set is **string, group, eye, two eyes, and false eye**. Clarify which stones are physically joined and which can only connect later. Then cover end-of-game concepts in section F before adding more rare tactical shapes.

| Working example | What to copy | What to verify by stepping through |
| --- | --- | --- |
| `liberty` | Mark the intersections that explain the definition. | Black has 4, then 3, then 5 distinct liberties. A diagonal alone never counts. |
| `capture` | Make the intervening reply explicit in all three languages. | After Black gives atari, White plays elsewhere. The final move removes exactly the two white stones at [1,2] and [2,2]. |
| `komi` | Use `none` when the explanation is clearer without animation. | Changing language updates the explanation. No board or playback controls appear. |

Write original diagrams and short EN, ZH and JA notes. Choose a stable ID and give each alias one meaning. Check traditional and simplified spelling, kana and romanization where useful. Avoid aliases that are ordinary fragments of unrelated words. For example, keep 呼吸点 for liberty and reserve ダメ for neutral points. Review translations of tactical shapes against a diagram before binding an alias.

For every new board, first identify the decisive move and expected result. Check the shape, moves and any forbidden recapture manually. Add an outcome assertion in the parser tests, repack and verify the actual asset, then check off exactly the entries shipped. Preserve previous entries. Avoid using a fixed pack size as the test of correctness.

---

## 1. Why `.json.gz` (with optional YAML authoring)?

| Concern | `.yaml.gz` on Android | `.json.gz` on Android |
| --- | --- | --- |
| Extra runtime dependency | Requires SnakeYAML / kaml (~300+ KB, R8 rules) | **Zero** — uses built-in `org.json` + `GZIPInputStream` |
| Parse speed on phone | Slower (indentation + type resolution) | Very fast |
| Human readability | Slightly nicer for hand-editing | Clean JSON in `docs/dictionaries/`, or author in YAML and compile with `scripts/pack_dictionary.py` |
| APK / download size | Small when gzipped | About 4.2 KiB for the eight starter entries |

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
   - Square board with real edges. Prefer 5–9 lines for small diagrams. A cropped position can lose liberties at an artificial edge.
   - Zero-indexed `[x, y]` coordinates (`x` grows right, `y` grows down).
   - `initialBlack`, `initialWhite`: initial stone lists.
   - `initialMarkers`, `step.markers`: `liberty`, `danger`, `forbidden_ko`, `triangle`, `circle`.
   - `steps`: `{ "color": "B"|"W", "x": int, "y": int, "note": LocalizedText, "markers": [...] }`.
   - `GoBoardEngine` computes captures and checks occupation and self-capture. Authors must check turn order and ko history. A forbidden-ko marker is a teaching cue.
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
   Reserved for future use. The current placeholder can show notes but cannot render SVG artwork. Use `go_board` or `none` for all new examples.

3. **`none`** — Pure text entry (for abstract concepts like *aji*, *sente*, *tenuki*, *moyo*).

---

## 3. Build & Validate Command

```sh
python3 scripts/pack_dictionary.py \
  docs/dictionaries/go_dictionary.json \
  feature/reader/src/main/assets/dictionaries/go_dictionary.json.gz
```

The script validates:
- `schemaVersion == 1`, unique entry `id`s, unique case-insensitive `aliases`
- Go board bounds, overlapping/duplicate stones, zero-liberty initial groups
- Occupation, suicide and automatic capture simulation at each step
- Valid marker types and coordinates
- Deterministic gzip compression (`mtime=0`)

If you prefer authoring in YAML, pass a `.yaml`/`.yml` file (requires `pyyaml`); output is always `.json.gz`.

---

## 4. Lookup and validation

Reader ships reviewed packs inside the APK. Keep dictionary content declarative. Avoid remote resources, JavaScript and browser rendering. A future SGF converter can translate setup stones, moves and labels into the same board schema at authoring time. Check board edges and branch choices during conversion.
- `core/model/.../CustomDictionary.kt` — `DictionaryPack`, `DictionaryEntry`, `DictionaryVisual`, `CustomDictionaryRegistry` (thread-safe background loader, O(1) exact alias hash index, longest-alias substring matcher, LRU Go simulation cache).
- `core/model/.../GoBoardEngine.kt` — Pure Go rules engine (liberties, captures, legality, snapshot simulation).
- `feature/reader/.../lookup/custom/DictionaryPackParser.kt` — `.json` / `.json.gz` parser with magic-byte detection.
- `feature/reader/.../lookup/custom/CustomDictionaryStore.kt` — Loads the bundled dictionaries from assets on `Dispatchers.IO`.
- `feature/reader/.../lookup/custom/DictionaryEntryCard.kt` — Self-contained Compose card + `AnimatedGoBoard` canvas.

- `feature/reader/.../lookup/TextLookupDialogs.kt` — Displays the native card for a matching term and retains external lookup and translation.

Follow the repository executor instructions in [AGENTS.md](../../AGENTS.md) for the focused Gradle check.

```sh
./gradlew :feature:reader:testDebugUnitTest --tests com.linleon.reader.feature.reader.lookup.* --warning-mode fail
```

In a TXT book select text and choose **Define**. Try an exact term, a phrase and an unrelated sentence. Step forward and backward, replay, change language and close the dialog. Check that the same passage remains visible and that a changed query does not inherit online consent.

---

## 5. Go terminology backlog

Status: ✅ implemented in `docs/dictionaries/go_dictionary.json` · ⬜ ready for next agent

### A. Fundamentals (基础规则)
| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ✅ | `liberty` | Liberty | 气 | 呼吸点 | `go_board` (5×5) |
| ✅ | `capture` | Capture | 提子 | 石を取る | `go_board` (5×5) |
| ✅ | `atari` | Atari | 打吃 | アタリ | `go_board` (5×5) |
| ✅ | `ko` | Ko | 劫 | コウ | `go_board` (6×6) |
| ✅ | `suicide` | Suicide (Self-capture) | 自杀手 / 禁入点 | 自殺手 | `go_board` (5×5) |
| ✅ | `eye` | Eye | 眼 | 眼 | `go_board` (5×5) |
| ✅ | `komi` | Komi | 贴目 | コミ | `none` |
| ✅ | `handicap` | Handicap | 让子 | 置き碁 | `svg_frames` or `go_board` |
| ✅ | `star_point` | Star point (Hoshi) | 星位 | 星 | `go_board` |
| ✅ | `dame` | Neutral point (Dame) | 单官 | ダメ | `go_board` |
| ✅ | `territory` | Territory | 目 / 地 | 地 | `go_board` |
| ✅ | `influence` | Influence | 外势 | 外勢 | `none` |

### B. Capture & Tactics (吃子与手筋)
| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ✅ | `snapback` | Snapback | 倒扑 | ウッテガエシ | `go_board` (6×6) |
| ✅ | `ladder` | Ladder | 征子 | シチョウ | `go_board` (7×7) |
| ✅ | `ladder_breaker` | Ladder breaker | 引征 | シチョウアタリ | `go_board` (9×9) |
| ✅ | `net` | Net (Geta) | 枷吃 | ゲタ | `go_board` (7×7) |
| ✅ | `double_atari` | Double atari | 双打吃 | 両アタリ | `go_board` (6×6) |
| ✅ | `throw_in` | Throw-in | 扑 | ホウリコミ | `go_board` (6×6) |
| ✅ | `squeeze` | Squeeze | 滚打包收 | シボリ | `go_board` (6×6) |
| ✅ | `connect_and_die` | Shortage of liberties (Oitoshi) | 接不归 | 追い落とし | `go_board` (6×6) |
| ✅ | `loose_ladder` | Loose ladder | 缓征 | ユルミシチョウ | `go_board` (9×9) |
| ✅ | `crane_nest` | Crane's nest | 鹤巢 | ツルの巣ごもり | `go_board` (7×7) |
| ✅ | `under_the_stones` | Under the stones | 乌龟不出头 / 石下 | 石の下 | `go_board` (7×7) |
| ✅ | `capturing_race` | Capturing race (Semeai) | 对杀 | 攻め合い | `go_board` (7×7) |
| ✅ | `tesuji` | Tesuji (Tactical stroke) | 手筋 | 手筋 | `go_board` |
| ✅ | `double_ko` | Double ko | 双劫 | 両コウ | `go_board` (7×7) |
| ✅ | `triple_ko` | Triple ko | 三劫循环 | 三コウ | `go_board` (7×7) |
| ✅ | `ko_threat` | Ko threat | 劫材 | コウ材 | `none` |
| ✅ | `eternal_life` | Eternal life (Chōsei) | 长生 | 長生 | `go_board` (7×7) |
| ✅ | `golden_chicken` | Golden chicken standing on one leg | 金鸡独立 | 金鶏独立 | `go_board` (6×6) |
| ✅ | `sacrifice` | Sacrifice | 弃子 | 捨て石 | `go_board` |

### C. Life & Death (死活 / Tsumego)
| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ✅ | `seki` | Seki (Mutual life) | 双活 | セキ | `go_board` (5×5) |
| ✅ | `two_eyes` | Two eyes | 两眼活棋 | 二眼 | `go_board` (6×6) |
| ✅ | `false_eye` | False eye | 假眼 | 欠け眼 | `go_board` (6×6) |
| ✅ | `straight_three` | Straight three | 直三 | 三目中手 | `go_board` (6×6) |
| ✅ | `bent_three` | Bent three | 曲三 | 曲がり三目 | `go_board` (6×6) |
| ✅ | `straight_four` | Straight four | 直四 | 直四 | `go_board` (6×6) |
| ✅ | `bent_four_in_corner` | Bent four in the corner | 盘角曲四 | 隅のマガリ四目 | `go_board` (6×6) |
| ✅ | `bulky_five` | Bulky five | 刀把五 | カサ五目 | `go_board` (6×6) |
| ✅ | `rabbity_six` | Rabbity six | 梅花六 / 葡萄六 | 丁四 / 花六 | `go_board` (6×6) |
| ✅ | `two_headed_dragon` | Two-headed dragon | 双头龙 | 双頭竜 | `go_board` |
| ✅ | `vital_point` | Vital point | 要点 | 急所 | `go_board` |
| ✅ | `carpenter_square` | Carpenter's square | 大猪嘴 | 大ゲイマ型死活 | `go_board` (7×7) |
| ✅ | `l_group` | L-group | 小猪嘴 | 隅のL字 | `go_board` (7×7) |
| ✅ | `nakade` | Nakade (Eye-filling shape) | 点杀 / 中手 | 中手 | `go_board` (6×6) |
| ✅ | `tsumego` | Tsumego (Life & death problem) | 死活题 | 詰碁 | `none` |

### D. Shapes & Basic Moves (棋形与着法)
| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ✅ | `tigers_mouth` | Tiger's mouth | 虎口 | カケツギ | `go_board` (5×5) |
| ✅ | `connection` | Solid connection | 粘 / 接 | ツギ | `go_board` (5×5) |
| ✅ | `hanging_connection` | Hanging connection | 挂粘 / 虎接 | カケツギ | `go_board` (5×5) |
| ✅ | `cut` | Cut | 断 | キリ | `go_board` (5×5) |
| ✅ | `crosscut` | Crosscut | 扭十字 | 切り違い | `go_board` (5×5) |
| ✅ | `hane` | Hane | 扳 | ハネ | `go_board` (5×5) |
| ✅ | `double_hane` | Double hane | 连扳 | 二段バネ | `go_board` (6×6) |
| ✅ | `wedge` | Wedge | 挤 / 挖 | ワリコミ | `go_board` (5×5) |
| ✅ | `clamp` | Clamp | 夹 | ハサミツケ | `go_board` (6×6) |
| ✅ | `peep` | Peep | 刺 | ノゾキ | `go_board` (5×5) |
| ✅ | `bamboo_joint` | Bamboo joint | 竹节 | タケフ | `go_board` (6×6) |
| ✅ | `empty_triangle` | Empty triangle | 空三角 | アキ三角 | `go_board` (5×5) |
| ✅ | `dango` | Dumpling shape | 愚形 / 凝形 | 団子 | `go_board` (6×6) |
| ✅ | `ponnuki` | Ponnuki (Diamond capture) | 拔花 / 开花 | ポン抜き | `go_board` (5×5) |
| ✅ | `extend` | Extend (Nobi) | 长 | ノビ | `go_board` (5×5) |
| ✅ | `push` | Push (Oshi) | 压 / 冲 | オシ | `go_board` (5×5) |
| ✅ | `block` | Block (Osae) | 挡 | オサエ | `go_board` (5×5) |
| ✅ | `attachment` | Attachment (Tsuke) | 靠 / 贴 | ツケ | `go_board` (5×5) |
| ✅ | `diagonal` | Diagonal move (Kosumi) | 尖 | コスミ | `go_board` (5×5) |
| ✅ | `one_space_jump` | One-space jump | 跳 | 一間トビ | `go_board` (5×5) |
| ✅ | `two_space_jump` | Two-space jump | 大跳 | 二間トビ | `go_board` (6×6) |
| ✅ | `knights_move` | Knight's move (Keima) | 飞 / 小飞 | ケイマ | `go_board` (6×6) |
| ✅ | `large_knights_move` | Large knight's move | 大飞 | 大ゲイマ | `go_board` (6×6) |
| ✅ | `pincer` | Pincer | 夹攻 | ハサミ | `go_board` (7×7) |
| ✅ | `shoulder_hit` | Shoulder hit | 镇 / 靠肩 | 肩ツキ | `go_board` (6×6) |
| ✅ | `cap` | Cap | 罩 / 镇头 | ボウシ | `go_board` (6×6) |
| ✅ | `descent` | Descent (Sagari) | 立 | サガリ | `go_board` (5×5) |
| ✅ | `crawl` | Crawl | 爬 | ハウ | `go_board` (6×6) |
| ✅ | `monkey_jump` | Monkey jump | 猴跳 | サルスベリ | `go_board` (7×7) |

### E. Opening, Strategy & Endgame (布局、中盘与官子)
| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ✅ | `fuseki` | Fuseki (Opening) | 布局 | 布石 | `none` or `svg_frames` |
| ✅ | `joseki` | Joseki (Corner pattern) | 定式 | 定石 | `go_board` (9×9) |
| ✅ | `approach` | Approach (Kakari) | 挂角 | カカリ | `go_board` (7×7) |
| ✅ | `enclosure` | Corner enclosure (Shimari) | 守角 | シマリ | `go_board` (7×7) |
| ✅ | `invasion` | Invasion | 打入 | 打ち込み | `go_board` (9×9) |
| ✅ | `reduction` | Reduction | 侵消 | 消し | `none` |
| ✅ | `moyo` | Moyo (Framework) | 模样 | 模様 | `svg_frames` or `none` |
| ✅ | `sente` | Sente (Initiative) | 先手 | 先手 | `none` |
| ✅ | `gote` | Gote | 后手 | 後手 | `none` |
| ✅ | `tenuki` | Tenuki (Play elsewhere) | 脱先 | 手抜き | `none` |
| ✅ | `aji` | Aji (Latent potential) | 味道 | 味 | `none` |
| ✅ | `sabaki` | Sabaki (Light shape) | 腾挪 | サバキ | `none` |
| ✅ | `yose` | Yose (Endgame) | 官子 | ヨセ | `go_board` (6×6) |
| ✅ | `probe` | Probe (Yosu-miru) | 试应手 | 様子見 | `none` |
| ✅ | `forcing_move` | Forcing move (Kikashi) | 利手 / 交换 | キカシ | `none` |
| ✅ | `overplay` | Overplay | 无理手 | 無理手 | `none` |
| ✅ | `blunder` | Blunder | 恶手 / 勺子 | 悪手 | `none` |
| ✅ | `myoshu` | Brilliant move (Myōshu) | 妙手 | 妙手 | `none` |
| ✅ | `three_three` | 3-3 invasion (San-san) | 点三三 | 三々入り | `go_board` (7×7) |
| ✅ | `double_approach` | Double approach | 双挂 | 両ガカリ | `go_board` (7×7) |
| ✅ | `haengma` | Shape flow (Haengma) | 行棋 / 步调 | 打ち回し | `none` |
| ✅ | `winrate` | Win rate (AI) | 胜率 | 勝率 | `none` |
| ✅ | `score_lead` | Score lead (AI) | 目差 | 目差 | `none` |

### F. Fill these gaps before adding rarer shapes

Start with connected stones, then life and death. Use one final position to compare both scoring methods and state the rules in each note. A pass is a rules concept here. Avoid inventing a board coordinate to simulate it.

| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ✅ | `string` | String / chain | 一串相连的棋子 | 連 | `go_board` |
| ✅ | `group` | Group | 棋块 | 一団 | `go_board` |
| ✅ | `living_group` | Living group | 活棋 | 生き | `go_board` |
| ✅ | `dead_group` | Dead group | 死棋 | 死に | `go_board` |
| ✅ | `prisoners` | Prisoners | 提掉的棋子 | アゲハマ | `go_board` |
| ✅ | `pass` | Pass | 停一手 | パス | `none` |
| ✅ | `resignation` | Resignation | 认输 | 投了 | `none` |
| ✅ | `area_scoring` | Area scoring | 数子法 | 面積計算 | `none` |
| ✅ | `territory_scoring` | Territory scoring | 数目法 | 地とアゲハマによる計算 | `none` |
| ✅ | `jigo` | Draw | 和棋 | 持碁 | `none` |
| ✅ | `superko` | Superko | 全局同形再现禁令 | 超コウ | `none` |

### G. Reading game commentary and tournament records

| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ✅ | `miai` | Interchangeable alternatives | 见合 | 見合い | `go_board` |
| ✅ | `thickness` | Thickness | 厚势 | 厚み | `go_board` |
| ✅ | `furikawari` | Exchange / trade | 转换 | 振り替わり | `go_board` |
| ✅ | `tengen` | Center point | 天元 | 天元 | `go_board` |
| ✅ | `komoku` | 3–4 point | 小目 | 小目 | `go_board` |
| ✅ | `byoyomi` | Overtime | 读秒 | 秒読み | `none` |
| ✅ | `nigiri` | Choosing colors | 猜先 | ニギリ | `none` |

### H. Joseki (定式)

| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ✅ | `komoku_attach_pull_back` | Komoku attach-and-extend joseki | 小目托退定式 | 小目つけ引き定石 | `go_board` (10×10) |
| ✅ | `komoku_kosumi_tsuke` | Komoku diagonal-attachment joseki | 小目尖顶定式 | 小目コスミツケ定石 | `go_board` (10×10) |
| ✅ | `komoku_high_approach_attach_outside` | Komoku high-approach outer attachment | 小目一间高挂外靠定式 | 小目一間高ガカリ外ヅケ定石 | `go_board` (10×10) |
| ✅ | `small_avalanche_joseki` | Small avalanche joseki | 小雪崩定式 | 小ナダレ定石 | `go_board` (10×10) |
| ✅ | `large_avalanche_joseki` | Large avalanche joseki | 大雪崩定式 | 大ナダレ定石 | `go_board` (10×10) |
| ✅ | `taisha_joseki` | Taisha joseki (Great slant) | 大斜定式 | 大斜掛け定石 | `go_board` (10×10) |
| ✅ | `magic_sword_joseki` | Magic sword joseki (Muramasa) | 妖刀定式 | 村正の妖刀 | `go_board` (10×10) |
| ✅ | `mi_yuting_flying_knife` | Mi Yuting's flying knife joseki | 芈氏飞刀 | 芈氏飛刀定石 | `go_board` (10×10) |
| ✅ | `modern_san_san_joseki` | Modern AI 3-3 double-hane joseki | 点三三连扳定式 | 三々入り連バネ定石 | `go_board` (9×9) |
| ✅ | `double_wing_joseki` | Double-approach (Ryōgakari) 3-3 joseki | 双飞燕定式 | 両ガカリ三々定石 | `go_board` (10×10) |
| ✅ | `star_point_one_space_low_pincer_joseki` | Star-point one-space low pincer joseki | 星位一间低夹定式 | 星の一間低バサミ定石 | `go_board` (10×10) |
| ✅ | `hoshi_press_extend_joseki` | Star-point press-and-extend joseki | 星位压长定式 | 星のオサエ伸び定石 | `go_board` (10×10) |
| ✅ | `takamoku_joseki` | Takamoku (4-5) outer-attachment joseki | 高目外靠定式 | 高目外ヅケ定石 | `go_board` (10×10) |
| ✅ | `mokuhazushi_joseki` | Mokuhazushi (3-5) pincer joseki | 目外定式 | 目外し定石 | `go_board` (10×10) |
| ✅ | `yigai_joseki` | Yigai (Leaning cover) joseki | 倚盖定式 | 倚蓋定石 | `go_board` (10×10) |
| ✅ | `daochuilian_joseki` | Inverted lotus joseki | 倒垂莲定式 | 倒垂蓮定石 | `go_board` (10×10) |
| ✅ | `ai_attach_enclosure_joseki` | AI attachment on knight's enclosure | 碰无忧角定式 | 小ゲイマジマリへのツケ定石 | `go_board` (10×10) |
| ✅ | `star_point_kosumi_tsuke_joseki` | Star-point diagonal-attachment joseki | 星位尖顶定式 | 星のコスミツケ定石 | `go_board` (10×10) |
| ✅ | `star_point_two_space_high_pincer_joseki` | Star-point two-space high pincer joseki | 星位二间高夹定式 | 星の二間高バサミ定石 | `go_board` (10×10) |
| ✅ | `star_point_double_hane_press_joseki` | Star-point press & counter-hane joseki | 星位靠压扳长定式 | 星のツケハネ定石 | `go_board` (10×10) |
| ✅ | `san_san_inside_turn_joseki` | 3-3 invasion top-hane joseki | 点三三外扳活角定式 | 三々入りハネ出し定石 | `go_board` (9×9) |
| ✅ | `komoku_one_space_low_pincer_joseki` | Komoku one-space low pincer joseki | 小目一间低夹定式 | 小目一間低バサミ定石 | `go_board` (10×10) |
| ✅ | `komoku_two_space_high_pincer_joseki` | Komoku two-space high pincer joseki | 小目二间高夹定式 | 小目二間高バサミ定石 | `go_board` (10×10) |
| ✅ | `komoku_large_knight_approach_joseki` | Komoku large-knight approach joseki | 小目大飞挂定式 | 小目大ゲイマガカリ定石 | `go_board` (10×10) |
| ✅ | `komoku_two_space_high_approach_joseki` | Komoku two-space high approach joseki | 小目二间高挂定式 | 小目二間高ガカリ定石 | `go_board` (10×10) |
| ✅ | `san_san_shoulder_hit_joseki` | 3-3 point shoulder-hit joseki | 三三肩冲定式 | 三々肩ツキ定石 | `go_board` (10×10) |

### I. Classic & Modern Fuseki (著名布局)

| Status | ID | English | 中文 | 日本語 | Visual |
| --- | --- | --- | --- | --- | --- |
| ✅ | `chinese_fuseki` | Chinese opening (Low Chinese) | 中国流 | 中国流布石 | `go_board` (19×19) |
| ✅ | `high_chinese_fuseki` | High Chinese opening | 高中国流 | 高い中国流 | `go_board` (19×19) |
| ✅ | `mini_chinese_fuseki` | Mini-Chinese opening | 迷你中国流 | ミニ中国流 | `go_board` (19×19) |
| ✅ | `kobayashi_fuseki` | Kobayashi opening | 小林流 | 小林流布石 | `go_board` (19×19) |
| ✅ | `sanrensei_fuseki` | Sanrensei (Three star points) | 三连星 | 三連星 | `go_board` (19×19) |
| ✅ | `cosmic_style_fuseki` | Cosmic style (Uchūryū) | 宇宙流 | 宇宙流 | `go_board` (19×19) |
| ✅ | `shusaku_fuseki` | Shusaku opening | 秀策流 | 秀策流 | `go_board` (19×19) |
| ✅ | `cross_komoku_fuseki` | Crossed komoku opening | 错小目 | たすき小目 | `go_board` (19×19) |
| ✅ | `facing_komoku_fuseki` | Facing komoku opening | 向小目 | 向かい小目 | `go_board` (19×19) |
| ✅ | `hoshi_no_worry_corner` | Star point & knight's enclosure | 星无忧角 | 星と小ゲイマジマリ | `go_board` (19×19) |
| ✅ | `diagonal_star_fuseki` | Diagonal star points (Tasuki) | 对角星 | タスキ星 | `go_board` (19×19) |
| ✅ | `shin_fuseki` | New opening (Shin-Fuseki) | 新布局 | 新布石 | `go_board` (19×19) |

### References for authors

- Check liberties and captures against the [Nihon Ki-in lesson](https://www.nihonkiin.or.jp/teach/lesson/school/atari.html) and [British Go Association introduction](https://britgo.org/intro/intro2.html).
- Check scoring distinctions in the [BGA rules comparison](https://britgo.org/general/itd/7.html). State the ruleset where a claim depends on it.
- Compare candidate names against the [BGA Japanese glossary](https://www.britgo.org/general/definitions.html) and [GoMagic multilingual glossary](https://gomagic.org/glossary-of-go-terms/). Keep regional synonyms in the same entry when they express the same concept.
- For future diagram conversion see [SGF FF4](https://www.red-bean.com/sgf/). Plain JSON remains the authoring path for the examples above.
