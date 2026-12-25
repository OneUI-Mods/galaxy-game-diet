#!/usr/bin/env python3
"""Galaxy Game Diet の KernelSU モジュール ZIP・署名済み release APK・SHA256SUMS.txt を生成する。"""

from argparse import ArgumentParser
from hashlib import sha256
from pathlib import Path
import shutil
import zipfile

UPDATE_BINARY = """#!/sbin/sh
umask 022
ui_print() { echo "$1"; }
OUTFD=$2
ZIPFILE=$3
ui_print "- Installing Galaxy Game Diet"
"""

UPDATER_SCRIPT = "#MAGISK\n"


def read_prop(prop_path: Path, key: str) -> str:
    """module.prop から指定キーの値を取得する。"""
    for line in prop_path.read_text(encoding="utf-8").splitlines():
        if line.startswith(f"{key}="):
            return line.split("=", 1)[1].strip()
    raise SystemExit(f"missing {key} in {prop_path}")


def package_module(mod_dir: Path, zip_path: Path) -> None:
    """配布用と APK 内蔵用の両方で同じ ZIP を生成する。"""
    zip_path.parent.mkdir(parents=True, exist_ok=True)
    fixed_time = (2026, 12, 6, 0, 0, 0)

    def add_bytes(zf: zipfile.ZipFile, arcname: str, data: bytes, mode: int = 0o644) -> None:
        info = zipfile.ZipInfo(arcname, date_time=fixed_time)
        info.create_system = 3  # ビルド環境にかかわらず UNIX の権限として記録する
        info.compress_type = zipfile.ZIP_DEFLATED
        info.external_attr = (mode & 0xFFFF) << 16
        zf.writestr(info, data, compresslevel=9)

    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
        add_bytes(zf, "META-INF/com/google/android/update-binary", UPDATE_BINARY.encode("utf-8"), 0o755)
        add_bytes(zf, "META-INF/com/google/android/updater-script", UPDATER_SCRIPT.encode("utf-8"), 0o644)
        for path in sorted(mod_dir.rglob("*")):
            if not path.is_file():
                continue
            rel = path.relative_to(mod_dir).as_posix()
            mode = 0o755 if path.suffix == ".sh" else 0o644
            add_bytes(zf, rel, path.read_bytes(), mode)


def main() -> None:
    parser = ArgumentParser()
    parser.add_argument("--asset-only", type=Path, help="指定先にモジュール ZIP だけを生成する")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    mod_dir = root / "module"
    if args.asset_only:
        package_module(mod_dir, args.asset_only)
        return

    dist_dir = root / "dist"
    version = read_prop(mod_dir / "module.prop", "version")
    zip_name = f"galaxy-game-diet-{version}.zip"
    zip_path = dist_dir / zip_name
    package_module(mod_dir, zip_path)

    checksum_lines = []
    zip_digest = sha256(zip_path.read_bytes()).hexdigest()
    checksum_lines.append(f"{zip_digest}  {zip_name}")
    print(f"ZIP: {zip_path} {zip_digest}")

    apk_src = root / "app" / "build" / "outputs" / "apk" / "release" / "app-release.apk"
    if apk_src.is_file():
        module_id = read_prop(mod_dir / "module.prop", "id")
        asset = f"assets/module/{module_id}.zip"
        with zipfile.ZipFile(apk_src) as apk:
            if apk.namelist().count(asset) != 1 or sha256(apk.read(asset)).hexdigest() != zip_digest:
                raise SystemExit("APK 内蔵のモジュール ZIP と配布 ZIP が一致しません")
        apk_name = f"galaxy-game-diet-{version}-release.apk"
        apk_dst = dist_dir / apk_name
        shutil.copy2(apk_src, apk_dst)
        apk_digest = sha256(apk_dst.read_bytes()).hexdigest()
        checksum_lines.append(f"{apk_digest}  {apk_name}")
        print(f"APK: {apk_dst} {apk_digest}")

    checksum_path = dist_dir / "SHA256SUMS.txt"
    checksum_path.write_text("\n".join(checksum_lines) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
