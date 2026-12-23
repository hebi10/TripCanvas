#!/usr/bin/env python3
"""Render ko-KR Play screenshots using only verified real Android QA PNGs.

Android screenshot pixels are never synthesized, cropped, retouched or annotated.
All editorial text sits outside the screenshot frame. No Play API calls.
"""
from __future__ import annotations

import argparse
import hashlib
import io
import json
import re
import sys
from datetime import date
from pathlib import Path
from zipfile import ZipFile

if __package__:
    from . import verify_listing_assets as checks
else:
    import verify_listing_assets as checks

try:
    from PIL import Image, ImageDraw, ImageFont
except ImportError as error:
    raise SystemExit("Pillow is required for this offline artwork step.") from error

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "assets" / "play-store" / "ko-KR"
TARGET_WIDTH = 1350
TARGET_HEIGHT = 2400
CAPTIONS = {
    "01-summary.png": ("제주에서 보낼 2박 3일", "출발 전 일정과 준비물을 한눈에 확인하세요"),
    "02-schedule.png": ("날짜별 여행 일정", "동문시장부터 함덕 해변까지 시간순으로 정리하세요"),
    "03-map.png": ("지도에서 보는 여행지", "날짜를 골라 방문할 장소와 위치를 확인하세요"),
    "04-bookings.png": ("항공권과 숙소 예약", "비행기 출발과 체크인 시각을 한곳에서 확인하세요"),
    "05-live.png": ("오늘의 여행", "다녀온 곳을 표시하고 지출도 바로 기록하세요"),
    "06-expenses.png": ("예산과 지출", "얼마를 썼고 얼마가 남았는지 확인하세요"),
    "07-settlement.png": ("동행자 정산", "각자 낸 돈과 부담액을 비교해 정산 제안을 검토하세요"),
    "08-report.png": ("여행 리포트", "다녀온 장소와 지출을 돌아보세요"),
}
DEFAULT_FONTS = {
    "bold": [
        "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc",
        "/usr/share/fonts/truetype/nanum/NanumGothicBold.ttf",
    ],
    "regular": [
        "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
        "/usr/share/fonts/truetype/nanum/NanumGothic.ttf",
    ],
}


def sha256(blob: bytes) -> str:
    return hashlib.sha256(blob).hexdigest()


def font_path(name: str, override: str | None) -> str:
    for candidate in ([override] if override else []) + DEFAULT_FONTS[name]:
        if candidate and Path(candidate).is_file():
            return candidate
    raise ValueError(f"Korean {name} font is missing; provide --font-{name}")


def validate_provenance(evidence: dict, zips: dict[str, Path]) -> tuple[str, dict]:
    source = evidence.get("main_sha")
    if not isinstance(source, str) or re.fullmatch(r"[a-f0-9]{40}", source) is None:
        raise ValueError("Expected verified 40-digit main_sha")
    runs = evidence.get("runs")
    if not isinstance(runs, dict) or set(runs) != set(checks.SUITES) or set(runs) != set(zips):
        raise ValueError("Exactly 2c, 3a and 3b successful QA runs are required")
    checked = {}
    for kind, path in zips.items():
        row = runs[kind]
        if (not isinstance(row, dict) or row.get("head_sha") != source or row.get("conclusion") != "success"
                or type(row.get("run_id")) is not int or row["run_id"] <= 0):
            raise ValueError(f"{kind} evidence was not verified for exact main")
        actual = sha256(path.read_bytes())
        if row.get("artifact_sha256") != actual:
            raise ValueError(f"{kind} screenshot ZIP hash differs from verified evidence")
        checked[kind] = {
            "run_id": row["run_id"], "sha256": actual, "head_sha": source,
            "conclusion": row["conclusion"], "captures": {},
        }
    return source, checked


def get_qa_png(path: Path, suite: str, filename: str) -> bytes:
    with ZipFile(path, "r") as zipped:
        matches = [
            name for name in zipped.namelist()
            if name.startswith("screenshots/") and name.endswith("/" + filename)
        ]
        if matches != [f"screenshots/{checks.SUITES[suite]}/{filename}"]:
            raise ValueError(f"Missing, misplaced or duplicate Android PNG {filename} in {path.name}")
        data = zipped.read(matches[0])
    with Image.open(io.BytesIO(data)) as image:
        if image.format != "PNG":
            raise ValueError(f"Expected Android PNG: {filename}")
        image.verify()
    with Image.open(io.BytesIO(data)) as image:
        width, height = image.size
    if width < 700 or height < 1200 or not (0.43 <= width / height <= 0.72):
        raise ValueError(f"Unexpected phone screenshot aspect for {filename}: {width}x{height}")
    return data


def compose(source_png: bytes, title: str, subtitle: str, fonts: tuple[str, str]) -> bytes:
    with Image.open(io.BytesIO(source_png)) as original:
        screen = original.convert("RGB")
        scale = min(1100 / screen.width, 1900 / screen.height)
        target = (round(screen.width * scale), round(screen.height * scale))
        screen = screen.resize(target, Image.Resampling.LANCZOS)

    result = Image.new("RGB", (TARGET_WIDTH, TARGET_HEIGHT), "#FFFFFF")
    d = ImageDraw.Draw(result)
    main = ImageFont.truetype(fonts[0], 70)
    sub = ImageFont.truetype(fonts[1], 36)
    footer = ImageFont.truetype(fonts[1], 25)
    d.text((110, 72), title, fill="#111111", font=main)
    d.text((110, 186), subtitle, fill="#555555", font=sub)
    d.line([(110, 298), (1240, 298)], fill="#D8D8D8", width=2)
    x = (TARGET_WIDTH - screen.width) // 2
    y = 365 + (1900 - screen.height) // 2
    result.paste(screen, (x, y))
    d.rectangle((x-2, y-2, x+screen.width+1, y+screen.height+1),
                outline="#BBBBBB", width=2)
    d.text((110, 2330), "TripCanvas  |  실제 Android 화면", fill="#666666", font=footer)
    output = io.BytesIO()
    result.save(output, format="PNG", optimize=True)
    return output.getvalue()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    for kind in ("2c", "3a", "3b"):
        parser.add_argument(f"--qa-{kind}", required=True, type=Path)
    parser.add_argument("--evidence", required=True, type=Path,
                        help="Reviewed GitHub Actions run IDs, exact main SHA and ZIP SHA-256")
    parser.add_argument("--output", required=True, type=Path,
                        help="Separate staging directory; not Play and not an automatic upload")
    parser.add_argument("--font-bold")
    parser.add_argument("--font-regular")
    parser.add_argument("--allow-replace-assets", action="store_true",
                        help="Requires completed human QA; not used for draft generation")
    args = parser.parse_args()
    output = args.output.resolve()
    if output == ASSETS.resolve() and not args.allow_replace_assets:
        raise ValueError("Refusing to replace checked-in store assets without explicit flag")
    if {p.name for p in output.glob("*.png")} - set(checks.specs(checks.JEJU_SCREENS)):
        raise ValueError("Use a separate staging directory without older store screenshots")
    zips = {kind: getattr(args, "qa_" + kind) for kind in ("2c", "3a", "3b")}
    evidence = json.loads(args.evidence.read_text(encoding="utf-8"))
    main_sha, verified = validate_provenance(evidence, zips)
    fonts = (font_path("bold", args.font_bold), font_path("regular", args.font_regular))

    # The regression captures still gate the batch. Only the eight Jeju originals go into the listing.
    for _, group, qa_name in checks.LEGACY_SCREENS:
        original = get_qa_png(zips[group], group, qa_name)
        verified[group]["captures"][qa_name] = sha256(original)
    outputs = []
    for icon in checks.BRAND:
        raw = (ASSETS / icon).read_bytes()
        outputs.append((icon, raw, "Existing verified TripCanvas icon/feature graphic"))
    for filename, group, qa_name in checks.JEJU_SCREENS:
        title, subtitle = CAPTIONS[filename]
        original = get_qa_png(zips[group], group, qa_name)
        digest = sha256(original)
        verified[group]["captures"][qa_name] = digest
        image = compose(original, title, subtitle, fonts)
        provenance = (f"Real Android {group} run {verified[group]['run_id']}; " +
                      f"{qa_name}; original_png_sha256={digest}")
        outputs.append((filename, image, provenance))
    manifest_entries = []
    for idx, (name, data, note) in enumerate(outputs):
        with Image.open(io.BytesIO(data)) as image:
            dimensions, mode = list(image.size), image.mode
        manifest_entries.append({
            "order": idx, "name": name, "size_bytes": len(data),
            "sha256": sha256(data), "pixels": dimensions,
            "mode": mode, "source": note
        })
    manifest = {
        "app": "TripCanvas", "package": "com.hebi.tripcanvas",
        "version_basis": f"Exact integrated main commit {main_sha}",
        "created_date": date.today().isoformat(),
        "store_locale": "ko-KR",
        "design": "neutral monochrome editorial; no gradient, shadow or rounded frame",
        "source_note": "Only framing and captions outside real Android screenshots; no screenshot edits",
        "source_main_sha": main_sha,
        "source_workflow_runs": verified,
        "files": manifest_entries
    }
    checks.check_manifest(manifest)
    output.mkdir(parents=True, exist_ok=True)
    for name, data, _ in outputs:
        (output / name).write_bytes(data)
    (output / "manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Prepared 8 real-UI screenshots and 2 unchanged brand assets in {output}")
    print(f"Exact verified main: {main_sha}. Manual visual review and Play API upload are separate.")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (ValueError, OSError, KeyError) as error:
        print(f"Error: {error}", file=sys.stderr)
        sys.exit(1)
