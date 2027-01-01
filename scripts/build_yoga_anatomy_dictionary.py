#!/usr/bin/env python3
"""Build the trilingual Yoga Anatomy & Poses dictionary pack (EN / ZH / JA).

Inspired by DK's *Science of Yoga*, each asana highlights engaged muscles in
coral-red and stretched muscles in teal on the 89-region Apache 2.0 anatomical
body map from vulovix/body-muscles (via anatomy_svg_lib.py).

Usage:
    python3 scripts/build_yoga_anatomy_dictionary.py \
        --out docs/dictionaries/yoga_anatomy_dictionary.json
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))
from anatomy_svg_lib import (  # noqa: E402
    BG_FILL,
    BG_STROKE,
    LABEL_INK,
    PRIMARY_FILL,
    STRETCH_FILL,
    make_body_map_svg,
)


def make_breath_svg(label_top: str, label_bottom: str) -> dict[str, Any]:
    """Clean breath/nervous-system diagram for Pranayama and physiology entries."""
    els = [
        f'<rect x="1" y="1" width="186" height="148" rx="10" fill="{BG_FILL}" stroke="{BG_STROKE}" stroke-width="1.0"/>',
        f'<circle cx="94" cy="66" r="36" fill="{STRETCH_FILL}" fill-opacity="0.16" stroke="{STRETCH_FILL}" stroke-width="2.0"/>',
        f'<circle cx="94" cy="66" r="22" fill="{PRIMARY_FILL}" fill-opacity="0.18" stroke="{PRIMARY_FILL}" stroke-width="1.6"/>',
        f'<path d="M 94 24 L 94 42 M 94 90 L 94 108" stroke="{STRETCH_FILL}" stroke-width="2.0"/>',
        f'<text x="94" y="70" font-size="10.5" font-weight="bold" text-anchor="middle" fill="{LABEL_INK}">{label_top}</text>',
        f'<text x="94" y="132" font-size="9" font-weight="bold" text-anchor="middle" fill="{LABEL_INK}">{label_bottom}</text>',
    ]
    svg = f'<svg viewBox="0 0 188 150" width="188" height="150">{"".join(els)}</svg>'
    return {
        "type": "svg_frames",
        "width": 188,
        "height": 150,
        "frames": [{"svg": svg, "durationMs": 2000}],
    }


def entry_pose(
    eid: str,
    en: str,
    zh: str,
    ja: str,
    sanskrit: str,
    category: str,
    aliases: list[str],
    summary_en: str,
    summary_zh: str,
    summary_ja: str,
    engaged: list[str],
    stretched: list[str],
) -> dict[str, Any]:
    return {
        "id": eid,
        "title": {"en": en, "zh": zh, "ja": ja},
        "reading": sanskrit,
        "category": category,
        "aliases": aliases,
        "summary": {"en": summary_en, "zh": summary_zh, "ja": summary_ja},
        "visual": make_body_map_svg(
            primary_regions=engaged,
            secondary_regions=stretched,
            secondary_is_stretch=True,
            footer_left="ANTERIOR",
            footer_right="POSTERIOR",
        ),
    }


def entry_anatomy(
    eid: str,
    en: str,
    zh: str,
    ja: str,
    reading: str,
    category: str,
    aliases: list[str],
    summary_en: str,
    summary_zh: str,
    summary_ja: str,
    primary: list[str],
    secondary: list[str] | None = None,
    visual_override: dict[str, Any] | None = None,
) -> dict[str, Any]:
    vis = visual_override or make_body_map_svg(
        primary_regions=primary,
        secondary_regions=secondary,
        secondary_is_stretch=True,
    )
    return {
        "id": eid,
        "title": {"en": en, "zh": zh, "ja": ja},
        "reading": reading,
        "category": category,
        "aliases": aliases,
        "summary": {"en": summary_en, "zh": summary_zh, "ja": summary_ja},
        "visual": vis,
    }


def build_entries() -> list[dict[str, Any]]:
    return [
        # ================= STANDING POSES =================
        entry_pose(
            "tadasana", "Mountain Pose", "山式", "山のポーズ", "Tadasana", "Standing Poses",
            ["mountain pose", "tadasana", "samasthiti", "山式", "山のポーズ", "タダーサナ"],
            "Foundational standing alignment posture. Engages the quadriceps, glutes, core, and spinal erectors to stack ears over shoulders, hips, and ankles while gently lengthening the spine. Red: engaged · Teal: lengthened.",
            "瑜伽站立基础体式。激活股四头肌、臀肌、核心与竖脊肌，使耳、肩、髋、踝成一直线并温和延展脊柱。红：发力 · 青：拉伸。",
            "立位の基本姿勢。大腿四頭筋・殿部・体幹・脊柱起立筋を穏やかに働かせ、全身の軸と背骨を整えます。赤：収縮・青：伸展。",
            ["quads", "abs", "erector_spinae"], ["calves", "chest"],
        ),
        entry_pose(
            "adho_mukha_svanasana", "Downward-Facing Dog", "下犬式", "下向きの犬のポーズ", "Adho Mukha Svanasana", "Standing Poses",
            ["downward-facing dog", "downward facing dog", "downward dog", "down dog", "adho mukha svanasana", "下犬式", "ダウンドッグ", "アドムカシュヴァーナーサナ"],
            "Inverted V-shape staple combining upper-body strength with a deep posterior-chain stretch. Engages deltoids, triceps, serratus anterior, and quadriceps; stretches hamstrings, calves, and lats.",
            "经典倒V形体式，兼顾上肢支撑与后表链深度拉伸。强化三角肌、肱三头肌、前锯肌与股四头肌；深度拉伸腘绳肌、小腿与背阔肌。",
            "上半身の支持力と背面全体のストレッチを同時に得る基本ポーズ。三角筋・上腕三頭筋・前鋸筋を働かせ、ハムストリングスとふくらはぎを伸ばします。",
            ["deltoid", "triceps", "serratus", "quads"], ["hamstrings", "calves", "lats"],
        ),
        entry_pose(
            "virabhadrasana_1", "Warrior I", "战士一式", "戦士のポーズ I", "Virabhadrasana I", "Standing Poses",
            ["warrior i", "warrior 1", "warrior one", "virabhadrasana i", "virabhadrasana 1", "战士一式", "英雄一式", "戦士のポーズ1", "ヴィラバドラーサナ1"],
            "Squared-hip lunge with arms lifted overhead. Strengthens the front quadriceps, glutes, and deltoids while deeply stretching the back hip flexors (psoas), calves, and chest.",
            "骨盆朝前的弓步举臂体式。强化前腿股四头肌、臀肌与三角肌，同时深度拉伸后侧屈髋肌（髂腰肌）、小腿与胸部。",
            "骨盤を正面に向けたランジ姿勢。前脚の大腿四頭筋・殿部と肩を強化しつつ、後脚の腸腰筋・ふくらはぎ・胸を伸ばします。",
            ["quads", "glutes", "deltoid"], ["hip_flexors", "calves", "chest"],
        ),
        entry_pose(
            "virabhadrasana_2", "Warrior II", "战士二式", "戦士のポーズ II", "Virabhadrasana II", "Standing Poses",
            ["warrior ii", "warrior 2", "warrior two", "virabhadrasana ii", "virabhadrasana 2", "战士二式", "英雄二式", "戦士のポーズ2", "ヴィラバドラーサナ2"],
            "Open-hip standing lunge building lower-body endurance and shoulder stamina. Engages front quads, gluteus medius, and deltoids while stretching the inner-thigh adductors and chest.",
            "髋部外展的站立弓步，提升下肢耐力与肩部稳定。强化前腿股四头肌、臀中肌与三角肌，拉伸大腿内侧内收肌与胸前。",
            "股関節を開いた力強いランジ。前脚の大腿四頭筋・中殿筋・三角筋を鍛え、内転筋と胸郭を広げます。",
            ["quads", "gluteus_medius", "deltoid"], ["adductors", "chest"],
        ),
        entry_pose(
            "virabhadrasana_3", "Warrior III", "战士三式", "戦士のポーズ III", "Virabhadrasana III", "Standing Poses",
            ["warrior iii", "warrior 3", "warrior three", "virabhadrasana iii", "virabhadrasana 3", "战士三式", "英雄三式", "戦士のポーズ3", "ヴィラバドラーサナ3"],
            "Single-leg horizontal balance forming a T-shape. Demands strong activation of the standing gluteus medius, hamstrings, erector spinae, and deep core while lengthening the standing calf and lifted hip.",
            "单腿水平T字平衡体式。强力激活支撑腿臀中肌、腘绳肌、竖脊肌与深层核心，并延展后侧链。",
            "片脚で水平にバランスを取るT字ポーズ。軸脚の中殿筋・ハムストリングス・脊柱起立筋・体幹を強く使います。",
            ["glutes", "gluteus_medius", "erector_spinae", "abs"], ["hamstrings", "calves"],
        ),
        entry_pose(
            "utthita_trikonasana", "Extended Triangle Pose", "三角伸展式", "三角のポーズ", "Utthita Trikonasana", "Standing Poses",
            ["triangle pose", "extended triangle", "trikonasana", "utthita trikonasana", "三角式", "三角伸展式", "三角のポーズ", "トリコナーサナ"],
            "Lateral standing fold with straight legs. Engages the quadriceps, gluteus medius, and upper obliques to support the torso while deeply stretching the lower obliques, hamstrings, and adductors.",
            "双腿伸直的站立侧弯体式。启动股四头肌、臀中肌与上侧腹斜肌支撑躯干，深度拉伸下侧腰腹、腘绳肌与大腿内侧。",
            "両脚を伸ばした立位側屈。大腿四頭筋・中殿筋・上側の腹斜筋で体幹を支え、ハムストリングス・内転筋・体側を伸ばします。",
            ["quads", "gluteus_medius"], ["obliques", "hamstrings", "adductors"],
        ),
        entry_pose(
            "utthita_parsvakonasana", "Extended Side Angle", "侧角伸展式", "体側を伸ばすポーズ", "Utthita Parsvakonasana", "Standing Poses",
            ["extended side angle", "side angle pose", "parsvakonasana", "utthita parsvakonasana", "侧角伸展式", "侧角式", "パールシュヴァコナーサナ"],
            "Deep open-hip lunge with a long diagonal side stretch from back heel to top fingertips. Strengthens front quads and glutes; stretches obliques, lats, and groin adductors.",
            "深弓步结合从后脚跟延伸至指尖的长斜线侧展。强化前腿股四头肌与臀肌，拉伸腹斜肌、背阔肌与腹股沟内收肌。",
            "深いランジから後脚のかかと〜指先まで体側を一直線に伸ばすポーズ。前脚を鍛えつつ腹斜筋・広背筋・内転筋を伸展します。",
            ["quads", "glutes"], ["obliques", "lats", "adductors"],
        ),
        entry_pose(
            "utkatasana", "Chair Pose", "幻椅式", "椅子のポーズ", "Utkatasana", "Standing Poses",
            ["chair pose", "fierce pose", "utkatasana", "幻椅式", "椅子式", "椅子のポーズ", "ウトゥカターサナ"],
            "Isometric standing squat with arms raised overhead. Heavily loads the quadriceps, glutes, core, and deltoids while challenging ankle dorsiflexion (soleus/calves) and thoracic extension.",
            "举臂等长深蹲体式。高强度激活股四头肌、臀大肌、核心与三角肌，同时拉伸比目鱼肌并挑战胸椎延展。",
            "腕を頭上へ上げた等尺性スクワット。大腿四頭筋・大殿筋・体幹・肩を強く鍛え、足首の背屈も高めます。",
            ["quads", "glutes", "deltoid", "abs"], ["calves", "lats"],
        ),
        entry_pose(
            "vrksasana", "Tree Pose", "树式", "木のポーズ", "Vrksasana", "Standing Poses",
            ["tree pose", "vrksasana", "vrikshasana", "树式", "木のポーズ", "ヴリクシャーサナ"],
            "Classic one-legged standing balance with external hip rotation. Trains ankle proprioception, standing gluteus medius, and quadriceps while gently opening the lifted hip's adductors.",
            "经典单腿髋外旋平衡体式。训练踝关节本体感觉、支撑腿臀中肌与股四头肌，温和打开抬起腿的内收肌。",
            "股関節を外旋させる定番の片脚バランス。足首の固有受容感覚・軸脚の中殿筋・大腿四頭筋を鍛え、内転筋を開きます。",
            ["gluteus_medius", "quads", "tibialis_anterior"], ["adductors", "hip_flexors"],
        ),
        entry_pose(
            "uttanasana", "Standing Forward Fold", "站立前屈式", "立位前屈のポーズ", "Uttanasana", "Standing Poses",
            ["standing forward fold", "forward fold", "uttanasana", "ardha uttanasana", "站立前屈", "前屈式", "立位前屈", "ウッターナーサナ"],
            "Hip-hinged forward fold decompressing the spine. Lightly engages the quadriceps to trigger reciprocal inhibition of the hamstrings, deepening the stretch through the hamstrings, calves, and erector spinae.",
            "以髋为轴的前屈体式，有助于脊柱减压。微启股四头肌可借助交互抑制放松腘绳肌，深化大腿后侧、小腿与竖脊肌拉伸。",
            "股関節から折る前屈。大腿四頭筋を軽く働かせることで相反抑制が起き、ハムストリングス・ふくらはぎ・背中が深く伸びます。",
            ["quads", "abs"], ["hamstrings", "calves", "erector_spinae"],
        ),
        entry_pose(
            "ardha_chandrasana", "Half Moon Pose", "半月式", "半月のポーズ", "Ardha Chandrasana", "Standing Poses",
            ["half moon pose", "half moon", "ardha chandrasana", "半月式", "半月のポーズ", "アルダチャンドラーサナ"],
            "Open-hip single-leg lateral balance. Strengthens the standing gluteus medius, quads, and obliques while stretching the standing hamstring and chest.",
            "髋部展开的单腿侧向平衡体式。强化支撑侧臀中肌、股四头肌与腹斜肌，同时拉伸支撑腿腘绳肌与胸廓。",
            "骨盤を横へ開く片脚バランス。軸脚の中殿筋・大腿四頭筋・腹斜筋を強化し、ハムストリングスと胸を伸ばします。",
            ["gluteus_medius", "quads", "obliques"], ["hamstrings", "chest"],
        ),
        entry_pose(
            "garudasana", "Eagle Pose", "鹰式", "鷲のポーズ", "Garudasana", "Standing Poses",
            ["eagle pose", "garudasana", "鹰式", "鷲のポーズ", "ガルダーサナ"],
            "Wrapped-limb single-leg balance that compresses then releases the hips and shoulders. Engages quads, adductors, and calves while deeply stretching the rhomboids, rear deltoids, and upper traps.",
            "双臂双腿交缠的单腿平衡体式。强化股四头肌、内收肌与小腿，深度拉伸肩胛间的菱形肌、三角肌后束与上斜方肌。",
            "手足を絡める片脚バランス。大腿四頭筋・内転筋を鍛えつつ、肩甲骨周りの菱形筋・三角筋後部・僧帽筋を深く伸ばします。",
            ["quads", "adductors", "calves"], ["rhomboids", "rear_deltoid", "traps"],
        ),
        entry_pose(
            "malasana", "Garland Pose (Yogi Squat)", "花环式 / 瑜伽蹲", "花輪のポーズ", "Malasana", "Standing Poses",
            ["garland pose", "yogi squat", "malasana", "花环式", "瑜伽蹲", "花輪のポーズ", "マラーサナ"],
            "Deep full-range squat restoring hip and ankle mobility. Engages the erector spinae and pelvic stabilizers to keep the chest lifted while deeply stretching the adductors, glutes, and soleus.",
            "全幅度深蹲体式，改善髋关节与踝关节活动度。启动竖脊肌保持胸腔挺立，深度拉伸内收肌、臀肌与比目鱼肌。",
            "股関節と足首の可動域を高める深いスクワット。脊柱起立筋で胸を引き上げつつ、内転筋・殿部・ヒラメ筋を伸ばします。",
            ["erector_spinae", "tibialis_anterior"], ["adductors", "glutes", "soleus"],
        ),

        # ================= SEATED & HIP-OPENING POSES =================
        entry_pose(
            "dandasana", "Staff Pose", "手杖式", "杖のポーズ", "Dandasana", "Seated & Hips",
            ["staff pose", "dandasana", "手杖式", "杖のポーズ", "ダンダーサナ"],
            "Seated counterpart to Mountain Pose with legs extended straight forward. Actively engages the erector spinae, deep core, and quadriceps while gently stretching the hamstrings and calves.",
            "坐姿版山式，双腿向前伸直。主动激活竖脊肌、核心与股四头肌以保持脊柱直立，温和拉伸腘绳肌与小腿。",
            "座位の基本姿勢。脊柱起立筋・体幹・大腿四頭筋を働かせて背骨を垂直に保ち、ハムストリングスとふくらはぎを軽く伸ばします。",
            ["erector_spinae", "quads", "abs"], ["hamstrings", "calves"],
        ),
        entry_pose(
            "paschimottanasana", "Seated Forward Bend", "坐立前屈式", "座位前屈のポーズ", "Paschimottanasana", "Seated & Hips",
            ["seated forward bend", "seated forward fold", "paschimottanasana", "坐立前屈", "背部伸展式", "パスチモッターナーサナ"],
            "Intense posterior-chain stretch performed from Staff Pose. Gently activates the quadriceps and hip flexors to fold from the pelvis, deeply lengthening the hamstrings, calves, and erector spinae.",
            "从手杖式进入的后表链深度拉伸。微启股四头肌与屈髋肌以从骨盆前折，充分延展腘绳肌、小腿与竖脊肌。",
            "長座からの深い前屈。大腿四頭筋と腸腰筋を軽く働かせて骨盤から倒し、ハムストリングス・ふくらはぎ・脊柱起立筋を伸ばします。",
            ["quads", "hip_flexors"], ["hamstrings", "calves", "erector_spinae"],
        ),
        entry_pose(
            "baddha_konasana", "Bound Angle (Butterfly) Pose", "束角式 / 蝴蝶式", "合蹠のポーズ", "Baddha Konasana", "Seated & Hips",
            ["bound angle pose", "butterfly pose", "cobbler pose", "baddha konasana", "束角式", "蝴蝶式", "合蹠のポーズ", "バッダコナーサナ"],
            "Seated hip opener with soles of the feet together and knees dropping wide. Engages the erector spinae and outer hip rotators while deeply stretching the inner-thigh adductors.",
            "双脚掌相对、双膝外展的坐姿开髋体式。启动竖脊肌与髋外旋肌，深度拉伸大腿内侧内收肌群。",
            "足裏を合わせて膝を開く座位の股関節オープンポーズ。脊柱起立筋を保ちつつ内転筋群を深くストレッチします。",
            ["erector_spinae", "gluteus_medius"], ["adductors"],
        ),
        entry_pose(
            "kapotasana_pigeon", "Pigeon Pose", "鸽子式", "鳩のポーズ", "Eka Pada Rajakapotasana", "Seated & Hips",
            ["pigeon pose", "sleeping pigeon", "eka pada rajakapotasana", "kapotasana", "鸽子式", "单腿鸽王式", "鳩のポーズ", "カポターサナ"],
            "Asymmetrical deep hip opener: deeply stretches the front leg's gluteus maximus, gluteus medius, and piriformis while lengthening the back leg's psoas and quadriceps.",
            "经典不对称深度开髋体式：深度拉伸前侧腿的臀大肌、臀中肌与梨状肌，同时充分延展后侧腿的髂腰肌与股四头肌。",
            "前脚の殿筋群・梨状筋と、後脚の腸腰筋・大腿四頭筋を同時に深く伸ばす非対称の股関節ストレッチポーズ。",
            ["erector_spinae"], ["glutes", "gluteus_medius", "hip_flexors", "quads"],
        ),
        entry_pose(
            "ardha_matsyendrasana", "Half Lord of the Fishes", "半鱼王扭转式", "半分の魚の王のポーズ", "Ardha Matsyendrasana", "Seated & Hips",
            ["half lord of the fishes", "seated spinal twist", "ardha matsyendrasana", "半鱼王式", "坐姿脊柱扭转", "アルダマッツィエンドラーサナ"],
            "Seated axial twist promoting thoracic spine mobility. Engages one side of the obliques and erector spinae to rotate cleanly while stretching the opposite obliques, glutes, and chest.",
            "坐姿脊柱扭转体式，提升胸椎旋转活动度。一侧腹斜肌与竖脊肌主动发力带动扭转，拉伸对侧腹斜肌、臀外侧与胸前。",
            "胸椎の回旋可動域を高める座位ツイスト。腹斜筋と脊柱起立筋を使って背骨を軸に捻り、反対側の体側と殿部を伸ばします。",
            ["obliques", "erector_spinae"], ["glutes", "chest", "rhomboids"],
        ),
        entry_pose(
            "gomukhasana", "Cow Face Pose", "牛面式", "牛の顔のポーズ", "Gomukhasana", "Seated & Hips",
            ["cow face pose", "gomukhasana", "牛面式", "牛の顔のポーズ", "ゴムカーサナ"],
            "Dual shoulder-and-hip opener stacking knees and clasping hands behind the back. Stretches the triceps, chest, anterior deltoid, and outer glutes simultaneously.",
            "上下肢同步开肩开髋体式：双膝叠放、双手背后相扣，同时深度拉伸肱三头肌、胸大肌、三角肌前束与臀外侧。",
            "膝を重ね背中で手を組む肩・股関節の同時オープンポーズ。上腕三頭筋・胸・肩前面・外側殿筋を同時に伸ばします。",
            ["erector_spinae"], ["triceps", "chest", "anterior_deltoid", "gluteus_medius"],
        ),
        entry_pose(
            "navasana", "Boat Pose", "船式", "船のポーズ", "Navasana", "Seated & Hips",
            ["boat pose", "paripurna navasana", "navasana", "船式", "舟のポーズ", "ナヴァーサナ"],
            "V-shaped seated core balance resting on the sitting bones. Intensely strengthens the rectus abdominis, deep transversus abdominis, hip flexors (iliopsoas), and quadriceps.",
            "坐骨支撑的V字核心平衡体式。高强度强化腹直肌、深层腹横肌、髂腰肌与股四头肌，同时拉伸腘绳肌。",
            "坐骨で支えるV字の体幹バランス。腹直筋・腹横筋・腸腰筋・大腿四頭筋を強く鍛え、ハムストリングスを伸ばします。",
            ["abs", "transverse_abs", "hip_flexors", "quads"], ["hamstrings"],
        ),
        entry_pose(
            "balasana", "Child's Pose", "婴儿式", "チャイルドポーズ", "Balasana", "Seated & Hips",
            ["child's pose", "childs pose", "child pose", "balasana", "婴儿式", "孩童式", "チャイルドポーズ", "バラーサナ"],
            "Restorative kneeling fold that calms the nervous system and encourages diaphragmatic back-body breathing. Gently stretches the erector spinae, lats, glutes, quadriceps, and tibialis anterior.",
            "修复性跪姿前屈，有助于舒缓神经系统并引导背部横膈膜呼吸。温和拉伸竖脊肌、背阔肌、臀肌、股四头肌与胫骨前肌。",
            "神経系を鎮め背面の呼吸を深める休息ポーズ。脊柱起立筋・広背筋・殿部・大腿四頭筋・すねを穏やかに伸ばします。",
            ["abs"], ["erector_spinae", "lats", "glutes", "tibialis_anterior"],
        ),
        entry_pose(
            "virasana", "Hero Pose", "英雄坐式", "割座 / 英雄のポーズ", "Virasana", "Seated & Hips",
            ["hero pose", "reclining hero", "virasana", "supta virasana", "英雄坐", "卧英雄式", "ヴィラーサナ"],
            "Kneeling seated posture with shins framing the hips. Deeply stretches the quadriceps, anterior ankles (tibialis anterior), and knees while keeping the spine upright.",
            "双小腿夹于髋部两侧的跪坐体式，深度拉伸股四头肌、脚背与胫骨前肌，同时保持脊柱中立挺拔。",
            "すねを骨盤の横に置く正座系ポーズ。背骨を立てたまま大腿四頭筋と足首前面（前脛骨筋）を深くストレッチします。",
            ["erector_spinae"], ["quads", "tibialis_anterior", "hip_flexors"],
        ),

        # ================= BACKBENDS & CHEST OPENERS =================
        entry_pose(
            "bhujangasana", "Cobra Pose", "眼镜蛇式", "コブラのポーズ", "Bhujangasana", "Backbends",
            ["cobra pose", "baby cobra", "bhujangasana", "眼镜蛇式", "コブラのポーズ", "ブジャンガーサナ"],
            "Prone spinal extension strengthening the back body. Engages the erector spinae, glutes, rhomboids, and triceps while opening the chest, rectus abdominis, and anterior deltoids.",
            "俯卧后弯体式，强化整个后侧链。激活竖脊肌、臀肌、菱形肌与肱三头肌，温和展开胸大肌、腹直肌与肩前侧。",
            "うつ伏せの脊柱伸展ポーズ。脊柱起立筋・殿部・菱形筋・上腕三頭筋を鍛えながら胸と腹部前面を開きます。",
            ["erector_spinae", "glutes", "rhomboids", "triceps"], ["chest", "abs", "anterior_deltoid"],
        ),
        entry_pose(
            "urdhva_mukha_svanasana", "Upward-Facing Dog", "上犬式", "上向きの犬のポーズ", "Urdhva Mukha Svanasana", "Backbends",
            ["upward-facing dog", "upward facing dog", "upward dog", "up dog", "urdhva mukha svanasana", "上犬式", "アップドッグ", "ウルドヴァムカシュヴァーナーサナ"],
            "Active arm-supported backbend lifting thighs off the mat. Strengthens triceps, wrists, erector spinae, and glutes while deeply stretching the chest, abs, and hip flexors.",
            "双臂支撑、大腿离地的主动后弯。强化肱三头肌、手腕、竖脊肌与臀肌，同时深度拉伸胸部、腹部与屈髋肌。",
            "太ももを床から浮かせるアクティブな後屈。腕・手首・背筋を強化しつつ、胸・腹部・腸腰筋を強く伸ばします。",
            ["triceps", "forearm", "erector_spinae", "glutes"], ["chest", "abs", "hip_flexors"],
        ),
        entry_pose(
            "setu_bandha", "Bridge Pose", "桥式", "橋のポーズ", "Setu Bandha Sarvangasana", "Backbends",
            ["bridge pose", "setu bandha", "setu bandha sarvangasana", "桥式", "小桥式", "橋のポーズ", "セツバンダーサナ"],
            "Supine backbend lifting the hips to open the anterior chain. Strengthens glutes, hamstrings, and erector spinae while stretching the hip flexors, quadriceps, chest, and neck.",
            "仰卧抬髋后弯体式，打开身体前侧。强化臀大肌、腘绳肌与竖脊肌，温和拉伸屈髋肌、股四头肌与胸前。",
            "仰向けで骨盤を持ち上げる後屈。大殿筋・ハムストリングス・脊柱起立筋を鍛え、腸腰筋・大腿四頭筋・胸を開きます。",
            ["glutes", "hamstrings", "erector_spinae"], ["hip_flexors", "quads", "chest"],
        ),
        entry_pose(
            "urdhva_dhanurasana", "Wheel Pose", "轮式", "輪のポーズ", "Urdhva Dhanurasana", "Backbends",
            ["wheel pose", "upward bow", "chakrasana", "urdhva dhanurasana", "轮式", "上轮式", "輪のポーズ", "ウルドヴァダヌラーサナ"],
            "Full-body arch backbend demanding shoulder mobility and posterior-chain power. Engages glutes, hamstrings, erector spinae, triceps, and deltoids; intensely stretches the chest, abs, hip flexors, and quads.",
            "全身大幅度拱桥后弯，需要良好的肩部活动度与后链力量。激活臀肌、腘绳肌、竖脊肌、三头肌与三角肌；深度拉伸胸、腹、屈髋肌与股四头肌。",
            "全身を大きく反らせる深い後屈。背面全体と腕・肩を力強く使い、胸・腹・腸腰筋・大腿四頭筋を最大限に伸ばします。",
            ["glutes", "hamstrings", "erector_spinae", "triceps", "deltoid"], ["chest", "abs", "hip_flexors", "quads"],
        ),
        entry_pose(
            "ustrasana", "Camel Pose", "骆驼式", "ラクダのポーズ", "Ustrasana", "Backbends",
            ["camel pose", "ustrasana", "骆驼式", "ラクダのポーズ", "ウシュトラーサナ"],
            "Kneeling chest-opening backbend. Engages the glutes, hamstrings, and spinal erectors to protect the lower back while deeply stretching the quadriceps, hip flexors, rectus abdominis, and chest.",
            "跪姿开胸后弯。启动臀肌、腘绳肌与竖脊肌稳定腰椎，深度拉伸股四头肌、屈髋肌、腹直肌与胸部。",
            "膝立ちの深い胸開き後屈。殿筋・ハムストリングス・背筋で腰を保護しながら、大腿前面・腸腰筋・腹部・胸を伸ばします。",
            ["glutes", "hamstrings", "erector_spinae"], ["quads", "hip_flexors", "abs", "chest"],
        ),
        entry_pose(
            "dhanurasana", "Bow Pose", "弓式", "弓のポーズ", "Dhanurasana", "Backbends",
            ["bow pose", "dhanurasana", "弓式", "弓のポーズ", "ダヌラーサナ"],
            "Prone backbend holding the ankles and kicking back into the hands. Strengthens glutes, hamstrings, and back extensors while stretching the chest, anterior deltoids, abs, and quads.",
            "俯卧抓踝后踢形成的弓形后弯。强化臀肌、腘绳肌与背部伸肌，深度拉开胸部、三角肌前束、腹部与股四头肌。",
            "うつ伏せで足首を掴み胸と太ももを引き上げる後屈。背面全体を鍛えつつ胸・肩前面・腹・大腿四頭筋を伸ばします。",
            ["glutes", "hamstrings", "erector_spinae"], ["chest", "anterior_deltoid", "abs", "quads"],
        ),
        entry_pose(
            "salabhasana", "Locust Pose", "蝗虫式", "バッタのポーズ", "Salabhasana", "Backbends",
            ["locust pose", "salabhasana", "shalabhasana", "蝗虫式", "バッタのポーズ", "シャラバーサナ"],
            "Pure active prone backbend with zero hand pushing. Directly builds strength in the erector spinae, gluteus maximus, hamstrings, rhomboids, and rear deltoids while opening the chest.",
            "无需手部借力的纯主动俯卧后弯。直接强化竖脊肌、臀大肌、腘绳肌、菱形肌与三角肌后束，并打开胸腔。",
            "手で押さずに背面の筋力だけで上体と脚を持ち上げる後屈。脊柱起立筋・大殿筋・ハムストリングス・菱形筋を直に強化します。",
            ["erector_spinae", "glutes", "hamstrings", "rhomboids", "rear_deltoid"], ["chest", "abs"],
        ),
        entry_pose(
            "marjaryasana_bitilasana", "Cat–Cow Stretch", "猫牛式", "キャット＆カウ", "Marjaryasana–Bitilasana", "Backbends",
            ["cat cow", "cat-cow", "cat pose", "cow pose", "marjaryasana", "bitilasana", "猫牛式", "猫式", "牛式", "キャットアンドカウ"],
            "Rhythmic tabletop flow alternating spinal flexion (Cat) and spinal extension (Cow) synchronized with breath. Mobilizes every vertebral segment, stretching both the erector spinae and abdominals.",
            "四足跪姿配合呼吸交替进行脊柱屈曲（猫式）与伸展（牛式），逐节灵活脊柱并交替拉伸竖脊肌与腹部。",
            "呼吸に合わせて脊柱の屈曲（猫）と伸展（牛）を繰り返す基本フロー。背骨全体と体幹を滑らかにほぐします。",
            ["abs", "serratus"], ["erector_spinae", "chest", "neck"],
        ),

        # ================= INVERSIONS, CORE & ARM BALANCES =================
        entry_pose(
            "chaturanga", "Four-Limbed Staff Pose", "四柱支撑式", "チャトランガ", "Chaturanga Dandasana", "Core & Arm Balances",
            ["chaturanga", "chaturanga dandasana", "four-limbed staff", "四柱支撑", "四柱式", "チャトランガ"],
            "Low yoga push-up hovering parallel to the mat. Builds serious strength in the triceps, chest, anterior deltoids, serratus anterior, and deep core (abs/obliques).",
            "身体平行悬浮于垫面之上的低位俯卧撑体式。强力锻炼肱三头肌、胸大肌、三角肌前束、前锯肌与深层核心。",
            "マットすれすれで体を水平に保つヨガのプッシュアップ姿勢。上腕三頭筋・胸・肩前面・前鋸筋・体幹を強く鍛えます。",
            ["triceps", "chest", "anterior_deltoid", "serratus", "abs"], ["forearm"],
        ),
        entry_pose(
            "phalakasana", "Plank Pose", "斜板式 / 平板支撑", "プランクポーズ", "Phalakasana", "Core & Arm Balances",
            ["plank pose", "high plank", "phalakasana", "kumbhakasana", "斜板式", "平板式", "プランクポーズ"],
            "Foundational isometric arm-and-core stabilizer aligning shoulders over wrists. Engages rectus abdominis, transversus abdominis, serratus anterior, deltoids, and quadriceps.",
            "经典等长核心与上肢稳定体式，肩在腕正上方。全面激活腹直肌、腹横肌、前锯肌、三角肌与股四头肌。",
            "手首の真上に肩を揃える基本の等尺性体幹ポーズ。腹直筋・腹横筋・前鋸筋・三角筋・大腿四頭筋を安定させます。",
            ["abs", "transverse_abs", "serratus", "deltoid", "quads"], ["calves"],
        ),
        entry_pose(
            "vasisthasana", "Side Plank Pose", "侧板式", "サイドプランク", "Vasisthasana", "Core & Arm Balances",
            ["side plank", "side plank pose", "vasisthasana", "侧板式", "侧平板", "サイドプランク", "ヴァシシュターサナ"],
            "Lateral single-arm balance strengthening the lateral core and shoulder girdle. Heavily recruits obliques, gluteus medius, deltoid, serratus anterior, and wrist stabilizers.",
            "单臂侧向平衡体式，强力塑造侧核心与肩带稳定。高度激活腹斜肌、臀中肌、三角肌、前锯肌与手腕稳定肌。",
            "片手で体を支える横向きバランス。腹斜筋・中殿筋・三角筋・前鋸筋・手首を総合的に鍛えます。",
            ["obliques", "gluteus_medius", "deltoid", "serratus", "forearm"], ["adductors"],
        ),
        entry_pose(
            "bakasana", "Crow / Crane Pose", "乌鸦式 / 鹤禅式", "カラスのポーズ", "Bakasana", "Core & Arm Balances",
            ["crow pose", "crane pose", "bakasana", "kakasana", "乌鸦式", "鹤禅式", "カラスのポーズ", "バカーサナ"],
            "Compact arm balance resting knees on the backs of the upper arms. Demands deep core compression (abs, hip flexors), serratus protraction, triceps, and wrist flexors.",
            "双膝抵于大臂后侧的手臂平衡体式。需要强劲的核心折叠力（腹肌、屈髋肌）、前锯肌前引、肱三头肌与前臂力量。",
            "上腕の後ろに膝を乗せるアームバランス。腹筋・腸腰筋の引き上げと前鋸筋・上腕三頭筋・前腕の支持力を使います。",
            ["abs", "serratus", "triceps", "forearm", "hip_flexors"], ["erector_spinae", "glutes"],
        ),
        entry_pose(
            "sirsasana", "Supported Headstand", "头倒立", "頭立ちのポーズ", "Salamba Sirsasana", "Inversions",
            ["headstand", "supported headstand", "sirsasana", "salamba sirsasana", "头倒立", "頭立ち", "シルシャーサナ"],
            "Classic inversion bearing most weight through the forearms and shoulders rather than the neck. Engages serratus anterior, deltoids, traps, core, and adductors to stack the body vertically.",
            "经典倒立体式，重心主要由前臂与肩带而非颈椎承担。激活前锯肌、三角肌、斜方肌、核心与内收肌以维持垂直倒立。",
            "首ではなく前腕と肩帯で体重を支える定番の逆転ポーズ。前鋸筋・三角筋・体幹・内転筋を働かせて軸を保ちます。",
            ["deltoid", "serratus", "traps", "abs", "adductors"], ["hip_flexors"],
        ),
        entry_pose(
            "sarvangasana", "Supported Shoulderstand", "肩倒立", "肩立ちのポーズ", "Salamba Sarvangasana", "Inversions",
            ["shoulderstand", "shoulder stand", "sarvangasana", "salamba sarvangasana", "肩倒立", "肩立ちのポーズ", "サルヴァンガーサナ"],
            "Inverted posture resting on the upper shoulders and upper arms with the chin gently tucked. Engages core, glutes, and triceps while deeply stretching the cervical extensors and upper traps.",
            "以肩背与大臂支撑的倒立体式。收紧核心、臀肌与肱三头肌以垂直抬腿，同时深度拉伸颈后伸肌与上斜方肌。",
            "肩と上腕で体を支える逆転ポーズ。体幹・殿部・上腕三頭筋を働かせつつ、首の後ろと僧帽筋上部を伸ばします。",
            ["abs", "glutes", "triceps"], ["neck", "traps"],
        ),
        entry_pose(
            "halasana", "Plow Pose", "犁式", "鋤のポーズ", "Halasana", "Inversions",
            ["plow pose", "plough pose", "halasana", "犁式", "鋤のポーズ", "ハラーサナ"],
            "Inverted spinal flexion bringing the toes to the floor behind the head. Deeply stretches the entire posterior chain—erector spinae, hamstrings, calves, and upper traps—while engaging the core.",
            "倒立脊柱前屈体式，双脚落于头后地面。深度拉伸竖脊肌、腘绳肌、小腿与上斜方肌整条后表链，同时启动核心。",
            "頭の後方へつま先を下ろす逆転前屈。脊柱起立筋・ハムストリングス・ふくらはぎ・僧帽筋上部を深く伸ばします。",
            ["abs", "quads"], ["erector_spinae", "hamstrings", "calves", "traps"],
        ),
        entry_pose(
            "viparita_karani", "Legs-Up-the-Wall Pose", "靠墙倒箭式", "壁に脚を上げるポーズ", "Viparita Karani", "Inversions",
            ["legs up the wall", "legs-up-the-wall", "viparita karani", "倒箭式", "靠墙倒箭式", "ヴィパリータカラニ"],
            "Gentle restorative inversion aiding venous return from the lower limbs and activating the parasympathetic nervous system, while passively lengthening the hamstrings.",
            "温和修复型倒立体式，促进下肢静脉回流、激活副交感神经系统，并被动轻柔地拉伸腘绳肌。",
            "下肢の血流循環を促し副交感神経を優位にする休息の逆転ポーズ。ハムストリングスを穏やかに緩めます。",
            ["abs"], ["hamstrings", "calves", "erector_spinae"],
        ),
        entry_pose(
            "savasana", "Corpse Pose", "挺尸式 / 摊尸式", "屍のポーズ", "Savasana", "Restorative",
            ["corpse pose", "savasana", "shavasana", "挺尸式", "摊尸式", "大休息式", "シャヴァーサナ"],
            "Final conscious relaxation posture allowing the nervous system to integrate practice, lowering heart rate, blood pressure, and cortisol through slow parasympathetic breathing.",
            "瑜伽练习收尾的深度有意识放松体式，通过缓慢呼吸激活副交感神经，降低心率与压力水平，整合练习效果。",
            "練習の最後に行う意識的な完全弛緩ポーズ。副交感神経を優位にして心拍と緊張を鎮め、練習の効果を定着させます。",
            [], ["chest", "abs", "hip_flexors", "erector_spinae"],
        ),

        # ================= PRANAYAMA (BREATHWORK) & BANDHAS =================
        entry_anatomy(
            "pranayama", "Pranayama (Breath Regulation)", "调息法 / 呼吸控制", "プラーナーヤーマ（調気法）", "Pranayama", "Pranayama & Bandhas",
            ["pranayama", "breathwork", "breath control", "调息", "调息法", "呼吸法", "プラーナーヤーマ"],
            "Voluntary regulation of inhalation, exhalation, and breath retention. Modulates autonomic nervous system balance, vagal tone, and respiratory efficiency.",
            "有意识地调控吸气、呼气与屏息的瑜伽呼吸练习，可调节自主神经平衡、提升迷走神经张力与呼吸效率。",
            "吸気・呼気・保息を意識的に制御するヨガの呼吸法。自律神経バランスと呼吸効率を整えます。",
            [], None,
            visual_override=make_breath_svg("PRANAYAMA", "INHALE · RETAIN · EXHALE"),
        ),
        entry_anatomy(
            "ujjayi", "Ujjayi Breath (Victorious Breath)", "乌佳依呼吸 / 胜利呼吸法", "ウジャイ呼吸", "Ujjayi Pranayama", "Pranayama & Bandhas",
            ["ujjayi", "ujjayi breath", "victorious breath", "ocean breath", "乌佳依呼吸", "胜利呼吸", "喉呼吸", "ウジャイ呼吸"],
            "Slow nasal breathing with a gentle narrowing of the glottis, creating a soft ocean-like sound that slows airflow, stabilizes core pressure, and anchors attention during Vinyasa flow.",
            "微收声门进行缓慢鼻呼吸，发出柔和如海浪般的声响；可减缓气流、稳定核心腹压并在流瑜伽中凝聚专注力。",
            "声門を軽く閉じて鼻からゆっくり呼吸し、波のような音を生む呼吸法。気流を遅くし集中力と体幹を安定させます。",
            [], None,
            visual_override=make_breath_svg("UJJAYI", "GENTLE GLOTTAL RESISTANCE"),
        ),
        entry_anatomy(
            "nadi_shodhana", "Alternate Nostril Breathing", "经络清理呼吸 / 交替鼻孔呼吸", "ナディショーダナ（片鼻呼吸）", "Nadi Shodhana", "Pranayama & Bandhas",
            ["nadi shodhana", "alternate nostril breathing", "anulom vilom", "交替鼻孔呼吸", "经络清理呼吸", "ナディショーダナ", "片鼻呼吸"],
            "Calming breath practice alternating inhalation and exhalation between the left and right nostrils to slow respiratory rate and promote parasympathetic relaxation.",
            "左右鼻孔交替吸呼的宁神呼吸法，可降低呼吸频率、舒缓焦虑并提升副交感神经活性。",
            "左右の鼻孔を交互に使ってゆっくり呼吸する鎮静法。呼吸数を下げ副交感神経の働きを高めます。",
            [], None,
            visual_override=make_breath_svg("NADI SHODHANA", "LEFT ↔ RIGHT BALANCE"),
        ),
        entry_anatomy(
            "kapalabhati", "Skull-Shining Breath", "圣光调息 / 颅骨闪耀呼吸", "カパーラバーティ", "Kapalabhati", "Pranayama & Bandhas",
            ["kapalabhati", "skull shining breath", "breath of fire", "圣光调息", "火呼吸", "カパーラバーティ"],
            "Energizing kriya pairing sharp, active abdominal contractions on the exhale with passive recoil inhales—strengthening the abdominals and clearing the airways.",
            "提神醒脑的洁净呼吸法：通过腹肌快速主动收缩完成有力呼气，吸气自然被动回弹，增强核心与气道通畅度。",
            "腹筋の素早い収縮で力強く息を吐き、吸気は自然に戻す活性呼吸法。体幹を刺激し頭をすっきりさせます。",
            ["abs", "transverse_abs"], ["chest"],
        ),
        entry_anatomy(
            "mula_bandha", "Mula Bandha (Root Lock)", "根锁 / 会阴收束法", "ムーラバンダ", "Mula Bandha", "Pranayama & Bandhas",
            ["mula bandha", "root lock", "pelvic floor lock", "根锁", "会阴收束", "ムーラバンダ"],
            "Subtle upward lift of the pelvic floor muscles that stabilizes the sacroiliac joint and lumbar spine during balances, transitions, and inversions.",
            "温和上提盆底肌群的内在收束，在平衡、串联与倒立体式中稳定骶髂关节与腰椎。",
            "骨盤底筋を穏やかに引き上げる内的ロック。バランスや逆転時に仙腸関節と腰椎を安定させます。",
            ["glutes", "adductors"], ["abs"],
        ),
        entry_anatomy(
            "uddiyana_bandha", "Uddiyana Bandha (Abdominal Lock)", "收腹收束法 / 脐锁", "ウディヤナバンダ", "Uddiyana Bandha", "Pranayama & Bandhas",
            ["uddiyana bandha", "abdominal lock", "upward flying lock", "收腹收束", "脐锁", "ウディヤナバンダ"],
            "Drawing the lower abdomen inward and upward beneath the ribcage via the transversus abdominis, creating spinal lift and core lightness in arm balances and jump-throughs.",
            "通过腹横肌将下腹向内向上收提至肋弓下方，为手臂平衡与穿越过渡提供脊柱上提与核心轻盈感。",
            "腹横筋で下腹部を内側・上方へ引き上げるロック。アームバランスやジャンプスルーで体幹の軽さを生みます。",
            ["transverse_abs", "abs"], ["erector_spinae"],
        ),
        entry_anatomy(
            "jalandhara_bandha", "Jalandhara Bandha (Throat Lock)", "收颌收束法 / 喉锁", "ジャーランダラバンダ", "Jalandhara Bandha", "Pranayama & Bandhas",
            ["jalandhara bandha", "throat lock", "chin lock", "收颌收束", "喉锁", "ジャーランダラバンダ"],
            "Lengthening the back of the neck and gently lowering the chin toward the sternum notch—used in pranayama retention and inversions to protect the cervical spine.",
            "拉长颈后侧并将下巴轻收向胸骨切迹，常用于调息屏息与倒立体式中以保护颈椎并温和刺激颈动脉窦。",
            "首の後ろを伸ばして顎を軽く引くロック。調気法の保息や肩立ちで頸椎を保護します。",
            ["neck"], ["traps"],
        ),

        # ================= YOGA ANATOMY & PHYSIOLOGY =================
        entry_anatomy(
            "diaphragm", "Thoracic Diaphragm", "横膈膜", "横隔膜", "primary breathing muscle", "Yoga Physiology",
            ["diaphragm", "diaphragmatic breathing", "belly breathing", "横膈膜", "腹式呼吸", "横隔膜"],
            "Dome-shaped muscle separating the chest and abdominal cavities. Flattens downward on inhalation to draw air into the lower lungs and domes upward on exhalation; central to slow yoga breathing.",
            "分隔胸腔与腹腔的穹顶状主要呼吸肌：吸气时下降扁平将空气吸入肺底，呼气时回弹上升，是瑜伽深呼吸的核心引擎。",
            "胸腔と腹腔を隔てるドーム状の主呼吸筋。吸気時に下がって肺底へ空気を取り込み、深いヨガ呼吸の要となります。",
            ["abs", "serratus"], ["chest"],
        ),
        entry_anatomy(
            "psoas_major", "Psoas Major", "腰大肌", "大腰筋", "deep hip flexor", "Yoga Physiology",
            ["psoas", "psoas major", "iliopsoas", "腰大肌", "髂腰肌", "大腰筋", "腸腰筋"],
            "Deep core muscle linking the lumbar vertebrae directly to the inner femur. Tightness from prolonged sitting restricts backbends and Warrior I; lengthened in lunges and Bridge Pose.",
            "直接连接腰椎与股骨内侧的深层核心屈髋肌。久坐易使其紧张从而限制后弯与战士一式，可通过弓步与桥式有效拉伸。",
            "腰椎と大腿骨内側を結ぶ深層筋。長時間の座位で硬くなると後屈や戦士のポーズ1を制限します。",
            ["hip_flexors"], ["erector_spinae", "quads"],
        ),
        entry_anatomy(
            "fascia", "Fascia & Myofascial Chains", "筋膜与肌筋膜链", "筋膜・アナトミートレイン", "connective tissue web", "Yoga Physiology",
            ["fascia", "myofascial", "connective tissue", "yin yoga", "筋膜", "阴瑜伽", "筋膜リリース"],
            "Continuous collagen-rich connective tissue web enveloping every muscle, bone, and organ. Slow, sustained holds (as in Yin Yoga) gently hydrate and remodel fascial tissue.",
            "包裹全身肌肉、骨骼与器官的连续胶原结缔组织网络。如阴瑜伽般缓慢持久的静态保持可温和滋润并重塑筋膜弹性。",
            "全身の筋・骨・臓器を連続的に包む結合組織網。陰ヨガのような穏やかで長いホールドが筋膜の滑走性を高めます。",
            ["erector_spinae", "hamstrings"], ["calves", "lats"],
        ),
        entry_anatomy(
            "vagus_nerve", "Vagus Nerve & Parasympathetic Tone", "迷走神经与副交感调节", "迷走神経・副交感神経", "rest-and-digest response", "Yoga Physiology",
            ["vagus nerve", "parasympathetic", "autonomic nervous system", "vagal tone", "迷走神经", "副交感神经", "迷走神経", "自律神経"],
            "Primary cranial nerve of the parasympathetic ('rest-and-digest') system. Slow exhales longer than inhales, humming breath, and Savasana stimulate vagal tone, lowering heart rate and stress.",
            "副交感神经（休息与消化系统）的核心脑神经。延长呼气、蜂鸣呼吸与挺尸式可刺激迷走神经张力，显著降低心率与应激反应。",
            "副交感神経の主要神経。吸気より長い呼気やシャヴァーサナによって活性化し、心拍数とストレス反応を鎮めます。",
            [], None,
            visual_override=make_breath_svg("VAGUS NERVE", "REST · DIGEST · RECOVER"),
        ),
        entry_anatomy(
            "proprioception", "Proprioception & Reciprocal Inhibition", "本体感觉与交互抑制", "固有受容感覚・相反抑制", "neuromuscular control", "Yoga Physiology",
            ["proprioception", "reciprocal inhibition", "muscle spindle", "golgi tendon organ", "本体感觉", "交互抑制", "固有受容感覚", "相反抑制"],
            "Proprioception is the brain's real-time sense of joint position (honed in Tree & Warrior III). Reciprocal inhibition relaxes a stretched muscle when its opposite muscle contracts—like engaging quads in a forward fold.",
            "本体感觉是大脑对关节位置的实时感知（树式、战士三式可强化）；交互抑制指主动肌收缩时拮抗肌自动放松的反射机制（如前屈时启动股四头肌以深化腘绳肌拉伸）。",
            "固有受容感覚は関節位置のリアルタイム感覚。相反抑制は主働筋を働かせると拮抗筋が緩む神経反射で、前屈を深める鍵です。",
            ["quads"], ["hamstrings"],
        ),
    ]


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--out",
        type=Path,
        default=Path("docs/dictionaries/yoga_anatomy_dictionary.json"),
    )
    args = parser.parse_args()

    entries = build_entries()
    pack = {
        "schemaVersion": 1,
        "packId": "yoga-anatomy-v1",
        "name": {
            "en": "Yoga Anatomy & Poses",
            "zh": "瑜伽解剖与体式词典",
            "ja": "ヨガ解剖学・アーサナ辞典",
        },
        "domain": "yoga-anatomy",
        "priority": 17,
        "categories": {
            "Standing Poses": {"en": "Standing Poses", "zh": "站立体式", "ja": "立位ポーズ"},
            "Seated & Hips": {"en": "Seated & Hips", "zh": "坐姿与开髋", "ja": "座位・股関節"},
            "Backbends": {"en": "Backbends", "zh": "后弯与开胸", "ja": "後屈"},
            "Core & Arm Balances": {"en": "Core & Arm Balances", "zh": "核心与手臂平衡", "ja": "体幹・アームバランス"},
            "Inversions": {"en": "Inversions", "zh": "倒立体式", "ja": "逆転ポーズ"},
            "Restorative": {"en": "Restorative", "zh": "修复放松", "ja": "リストラティブ"},
            "Pranayama & Bandhas": {"en": "Pranayama & Bandhas", "zh": "调息与收束", "ja": "調気法・バンダ"},
            "Yoga Physiology": {"en": "Yoga Physiology", "zh": "瑜伽生理学", "ja": "ヨガ生理学"},
        },
        "entries": entries,
    }

    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(pack, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {len(entries)} entries to {args.out}")


if __name__ == "__main__":
    main()
