#!/usr/bin/env python3
"""独立跨厂商主题包体检工具（对标 HomeTint、VFont、originos-itz-theme-studio、android-theme-tool、miui-perfect-icons）。

只使用 Python 标准库（若已安装 Pillow，额外检查关键图片尺寸与格式）；既可作为命令行工具批量体检，
也可被测试脚本直接导入调用 ``audit_theme()``。
"""
from __future__ import annotations

import argparse
from io import BytesIO
import json
from pathlib import Path
import re
import stat
import struct
import sys
import xml.etree.ElementTree as ET
from xml.parsers import expat
import zlib
from zipfile import BadZipFile, ZIP_STORED, ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "framework"))
from theme_vendors import REQUIRED_FILES, VENDORS, format_max_bytes

try:
    from PIL import Image, ImageDraw, ImageFont
except ImportError:  # pragma: no cover
    Image = None
    ImageDraw = None
    ImageFont = None

MIB = 1024 * 1024
MAX_XML_BYTES = 16 * MIB
MAX_FONT_BYTES = 16 * MIB
MAX_IMAGE_BYTES = 32 * MIB
MAX_SCRIPT_BYTES = 1 * MIB
MAX_ENTRY_BYTES = 256 * MIB
MAX_NESTED_ZIP_BYTES = 256 * MIB
MAX_NESTED_ZIPS = 256
MAX_AUDIT_TOTAL_BYTES = 1024 * MIB
MAX_COMPRESSION_RATIO = 100
RATIO_CHECK_MIN_BYTES = 1 * MIB
READ_CHUNK_BYTES = 65536
MAX_IMAGE_DIM = 8192
MAX_IMAGE_PIXELS = 4096 * 4096
MAX_FONT_SIZE = 512
if Image is not None:
    Image.MAX_IMAGE_PIXELS = min(Image.MAX_IMAGE_PIXELS, MAX_IMAGE_PIXELS) if Image.MAX_IMAGE_PIXELS else MAX_IMAGE_PIXELS
    _IMAGE_ERRORS = (OSError, ValueError, SyntaxError, Image.DecompressionBombError)
else:  # pragma: no cover
    _IMAGE_ERRORS = (OSError, ValueError, SyntaxError)


class _BudgetExceededError(ValueError):
    """Raised when a theme archive violates decompression, nesting, or safety limits."""


class _AuditBudget:
    def __init__(
        self,
        max_total_bytes: int = MAX_AUDIT_TOTAL_BYTES,
        max_nested_zips: int = MAX_NESTED_ZIPS,
    ):
        self.max_total_bytes = max_total_bytes
        self.max_nested_zips = max_nested_zips
        self.total_bytes = 0
        self.nested_zips = 0

    def consume(self, nbytes: int, label: str = ""):
        self.total_bytes += nbytes
        if self.total_bytes > self.max_total_bytes:
            raise _BudgetExceededError(
                f"[{label}] 解压总字节数超出预算：{self.total_bytes} > {self.max_total_bytes}"
            )

    def enter_nested(self, label: str = ""):
        self.nested_zips += 1
        if self.nested_zips > self.max_nested_zips:
            raise _BudgetExceededError(
                f"[{label}] 嵌套 ZIP 数量超出预算：{self.nested_zips} > {self.max_nested_zips}"
            )
HW_WEATHER_FILES = (
    "sunny.png", "cloudy.png", "mostlycloudy.png", "most-cloudy-night.png",
    "rain.png", "showers.png", "snow.png", "fog.png", "haze.png",
    "thundershowers.png", "windy.png", "cold.png", "hot.png", "duststorm.png", "unknown.png",
)

MTZ_DESIGNER_STATION_WARN_BYTES = 80 * MIB
EDITOR_VERSION_RE = re.compile(r"[0-9]{4,6}")
ASCII_STEM_RE = re.compile(r"[A-Za-z0-9_ ]+")
DIGITS_9_RE = re.compile(r"[1-9][0-9]{8}")
COLOR_SKIP_EXACT = {"themeInfo.xml", "themeinfo.xml"}
COLOR_SKIP_PREFIX = ("picture/", "previews/", "descriptions/", "resources/")
COLOR_VER_RE = re.compile(r"^(.*)_(\d{2,3})$")

HYPEROS_ALIASES = tuple(tuple(p) for p in VENDORS["hyperos"]["aliases"])
HUAWEI_ALIASES = tuple(tuple(p) for p in VENDORS["huawei"]["aliases"])
HONOR_ALIASES = tuple(tuple(p) for p in VENDORS["honor"]["aliases"])
VIVO_ALIASES = tuple(tuple(p) for p in VENDORS["vivo"]["aliases"])
COLOROS_ALIASES = tuple(tuple(p) for p in VENDORS["coloros"]["aliases"])

FORMAT_MAX_BYTES = format_max_bytes()
HWT_HNT_REQUIRED = REQUIRED_FILES["hwt_hnt"]
HWT_TABLET_REQUIRED = REQUIRED_FILES["hwt_tablet"]
HNT_LAND_REQUIRED = REQUIRED_FILES["hnt_land"]
MTZ_REQUIRED = REQUIRED_FILES["mtz"]
ITZ_REQUIRED = REQUIRED_FILES["itz"]
COLOR_REQUIRED = REQUIRED_FILES["color"]
MAGISK_REQUIRED = REQUIRED_FILES["magisk"]


def detect_format(path: Path, explicit: str | None = None) -> str:
    if explicit:
        fmt = explicit.lower().lstrip(".")
        if fmt not in FORMAT_MAX_BYTES:
            raise ValueError(f"不支持的主题格式：{explicit}")
        return fmt
    lower_name = path.name.lower()
    if lower_name.endswith("magisk.zip"):
        return "magisk"
    suffix = path.suffix.lower().lstrip(".")
    if suffix in ("itz", "mtz", "hwt", "hnt", "theme"):
        return suffix
    with ZipFile(path) as zf:
        names = set(zf.namelist())
    if "module.prop" in names and "customize.sh" in names:
        return "magisk"
    if "themeInfo.xml" in names:
        return "theme"
    if "com.miui.home" in names:
        return "mtz"
    if "launcher/iconsize.xml" in names:
        return "itz"
    if "description.xml" in names:
        with ZipFile(path) as zf:
            text = _safe_read(zf, "description.xml", MAX_XML_BYTES, label=path.name).decode("utf-8", errors="ignore")
        if "<HnTheme" in text:
            return "hnt"
        if "<HwTheme" in text:
            return "hwt"
        if "miuiAdapterVersion" in text or "uiVersion" in text:
            return "mtz"
        return "itz"
    raise ValueError(f"无法自动识别主题格式：{path.name}，请通过 --format 指定")


def _check_safe_path(name: str, is_dir: bool) -> str | None:
    if not name or name.startswith("/") or "\\" in name or ":" in name:
        return "路径非法（空路径、绝对路径或含反斜杠/冒号）"
    if any(ord(ch) < 32 or ord(ch) == 127 for ch in name):
        return "路径包含控制字符"
    trimmed = name[:-1] if is_dir else name
    if not trimmed:
        return "目录路径为空"
    parts = trimmed.split("/")
    if any(p in ("", ".", "..") for p in parts):
        return "路径包含空段或越界段（. / ..）"
    return None


def _is_special_zip_entry(info) -> bool:
    mode = info.external_attr >> 16
    ftype = stat.S_IFMT(mode)
    if stat.S_ISLNK(mode):
        return True
    return ftype != 0 and ftype not in (stat.S_IFREG, stat.S_IFDIR)


def _safe_read(
    zf: ZipFile,
    name: str,
    max_bytes: int = MAX_IMAGE_BYTES,
    budget: _AuditBudget | None = None,
    *,
    label: str = "",
) -> bytes:
    info = zf.getinfo(name)
    if _is_special_zip_entry(info):
        raise _BudgetExceededError(f"[{label or name}] 拒绝读取软链或特殊条目：{name}")
    if info.file_size > max_bytes:
        raise _BudgetExceededError(f"[{label or name}] 条目超出大小上限：{name} ({info.file_size} > {max_bytes})")
    chunks: list[bytes] = []
    size = 0
    with zf.open(info, "r") as fp:
        while True:
            chunk = fp.read(READ_CHUNK_BYTES)
            if not chunk:
                break
            n = len(chunk)
            size += n
            if size > max_bytes:
                raise _BudgetExceededError(f"[{label or name}] 条目解压超出大小上限：{name} (> {max_bytes})")
            if size >= RATIO_CHECK_MIN_BYTES and (
                info.compress_size <= 0 or size > info.compress_size * MAX_COMPRESSION_RATIO
            ):
                raise _BudgetExceededError(f"[{label or name}] 条目压缩比异常：{name}")
            if budget is not None:
                budget.consume(n, label or name)
            chunks.append(chunk)
    return b"".join(chunks)


def _check_zip_crc_budgeted(
    zf: ZipFile,
    label: str,
    errors: list[str],
    budget: _AuditBudget | None = None,
):
    for info in zf.infolist():
        if info.is_dir():
            continue
        if _is_special_zip_entry(info):
            errors.append(f"[{label}] 禁止包含软链或特殊条目：{info.filename}")
            continue
        if info.file_size > MAX_ENTRY_BYTES:
            raise _BudgetExceededError(
                f"[{label}] 条目超出大小上限：{info.filename} ({info.file_size} > {MAX_ENTRY_BYTES})"
            )
        size = 0
        try:
            with zf.open(info, "r") as fp:
                while True:
                    chunk = fp.read(READ_CHUNK_BYTES)
                    if not chunk:
                        break
                    n = len(chunk)
                    size += n
                    if size > MAX_ENTRY_BYTES:
                        raise _BudgetExceededError(
                            f"[{label}] 条目解压超出大小上限：{info.filename} (> {MAX_ENTRY_BYTES})"
                        )
                    if size >= RATIO_CHECK_MIN_BYTES and (
                        info.compress_size <= 0 or size > info.compress_size * MAX_COMPRESSION_RATIO
                    ):
                        raise _BudgetExceededError(f"[{label}] 条目压缩比异常：{info.filename}")
                    if budget is not None:
                        budget.consume(n, label)
        except _BudgetExceededError:
            raise
        except (BadZipFile, RuntimeError, zlib.error, EOFError):
            errors.append(f"[{label}] ZIP CRC 校验失败：{info.filename}")
            return


def _open_image_checked(raw: bytes):
    im = Image.open(BytesIO(raw))
    try:
        w, h = im.size
        if w <= 0 or h <= 0 or w > MAX_IMAGE_DIM or h > MAX_IMAGE_DIM or w * h > MAX_IMAGE_PIXELS:
            raise ValueError(f"图片尺寸超出上限（{MAX_IMAGE_DIM}px / {MAX_IMAGE_PIXELS} 像素）：{w}×{h}")
        return im
    except Exception:
        im.close()
        raise


def _check_zip_container(
    zf: ZipFile,
    label: str,
    errors: list[str],
    budget: _AuditBudget | None = None,
) -> list[str]:
    _check_zip_crc_budgeted(zf, label, errors, budget)
    infos = zf.infolist()
    names = {info.filename for info in infos}
    seen_lower: set[str] = set()
    for info in infos:
        name = info.filename
        is_dir = info.is_dir()
        path_err = _check_safe_path(name, is_dir)
        if path_err:
            errors.append(f"[{label}] {path_err}：{name}")
            continue
        if (info.flag_bits & 0x08) != 0:
            errors.append(f"[{label}] 包含 Data Descriptor 标志（bit 3）：{name}")
        if info.create_system != 0:
            errors.append(f"[{label}] 非 DOS/FAT 来源（create_system={info.create_system}）：{name}")
        if zf.fp is not None:
            try:
                pos = zf.fp.tell()
                zf.fp.seek(info.header_offset)
                lfh = zf.fp.read(30)
                zf.fp.seek(pos)
                if len(lfh) == 30 and lfh[:4] == b"PK\x03\x04":
                    lfh_flags, lfh_method, lfh_crc, lfh_csize, lfh_size = struct.unpack(
                        "<HHIII", lfh[6:10] + lfh[14:26]
                    )
                    if (lfh_flags & 0x08) != 0:
                        errors.append(f"[{label}] LFH 包含 Data Descriptor 标志（bit 3）：{name}")
                    if (lfh_flags != info.flag_bits or lfh_method != info.compress_type
                            or lfh_crc != info.CRC or lfh_csize != info.compress_size
                            or lfh_size != info.file_size):
                        errors.append(f"[{label}] LFH 与中央目录头不一致：{name}")
            except OSError:
                pass
        expected_attr = 0x10 if is_dir else 0x20
        if info.external_attr != expected_attr:
            errors.append(f"[{label}] DOS 属性异常（{info.external_attr:#x} != {expected_attr:#x}）：{name}")
        if is_dir:
            if info.compress_type != ZIP_STORED or info.file_size != 0:
                errors.append(f"[{label}] 目录项须为 STORED 且大小为 0：{name}")
        elif info.file_size > 0 and (info.CRC == 0 or info.compress_size == 0):
            errors.append(f"[{label}] 非空文件缺少有效 CRC 或压缩大小：{name}")
        low = name if label.endswith(":com.vivo.card") else name.lower()
        if low in seen_lower:
            errors.append(f"[{label}] 存在大小写重名条目：{name}")
        seen_lower.add(low)
        trimmed = name.rstrip("/")
        if "/" in trimmed:
            parts = trimmed.split("/")[:-1]
            acc = ""
            for part in parts:
                acc += part + "/"
                if acc not in names:
                    errors.append(f"[{label}] 缺少显式父目录项：{acc}（针对 {name}）")
    return [i.filename for i in infos]


def _reject_xml_dtd(*_args, **_kwargs):
    raise ET.ParseError("禁止 <!DOCTYPE>/<!ENTITY> 声明")


def _parse_xml_bytes(raw: bytes, name: str, label: str, errors: list[str]) -> ET.Element | None:
    if len(raw) > MAX_XML_BYTES:
        errors.append(f"[{label}] XML 超出大小上限（{name}）：{len(raw)} > {MAX_XML_BYTES}")
        return None
    builder = ET.TreeBuilder()
    expat_parser = expat.ParserCreate(None, "}")
    if hasattr(expat_parser, "SetParamEntityParsing"):
        expat_parser.SetParamEntityParsing(expat.XML_PARAM_ENTITY_PARSING_NEVER)
    expat_parser.buffer_text = True
    expat_parser.StartDoctypeDeclHandler = _reject_xml_dtd
    expat_parser.EntityDeclHandler = _reject_xml_dtd
    expat_parser.UnparsedEntityDeclHandler = _reject_xml_dtd
    expat_parser.NotationDeclHandler = _reject_xml_dtd
    expat_parser.ExternalEntityRefHandler = _reject_xml_dtd

    def _ns(tag: str) -> str:
        return "{" + tag if "}" in tag else tag

    def _start(tag: str, attrs: dict):
        builder.start(_ns(tag), {_ns(k): v for k, v in attrs.items()})

    def _end(tag: str):
        builder.end(_ns(tag))

    expat_parser.StartElementHandler = _start
    expat_parser.EndElementHandler = _end
    expat_parser.CharacterDataHandler = builder.data
    try:
        expat_parser.Parse(raw, True)
        return builder.close()
    except (expat.ExpatError, ET.ParseError) as exc:
        errors.append(f"[{label}] XML 解析失败（{name}）：{exc}")
        return None


def _parse_xml(
    zf: ZipFile,
    name: str,
    label: str,
    errors: list[str],
    budget: _AuditBudget | None = None,
) -> ET.Element | None:
    try:
        raw = _safe_read(zf, name, MAX_XML_BYTES, budget, label=label)
    except KeyError:
        errors.append(f"[{label}] 缺少 XML 文件：{name}")
        return None
    return _parse_xml_bytes(raw, name, label, errors)


def _open_nested(
    outer: ZipFile,
    name: str,
    label: str,
    errors: list[str],
    budget: _AuditBudget | None = None,
) -> ZipFile | None:
    try:
        outer.getinfo(name)
    except KeyError:
        errors.append(f"[{label}] 缺少内嵌模块 ZIP：{name}")
        return None
    if budget is not None:
        budget.enter_nested(f"{label}:{name}")
    raw = _safe_read(outer, name, MAX_NESTED_ZIP_BYTES, budget, label=f"{label}:{name}")
    try:
        zf = ZipFile(BytesIO(raw))
    except BadZipFile as exc:
        errors.append(f"[{label}] 内嵌模块不是有效 ZIP（{name}）：{exc}")
        return None
    # 最小 22 字节空 ZIP 不包含任何条目，跳过 create_system 等条目检查，仅校验完整性。
    if zf.infolist():
        _check_zip_container(zf, f"{label}:{name}", errors, budget)
    else:
        _check_zip_crc_budgeted(zf, f"{label}:{name}", errors, budget)
    return zf


def _png_size(raw: bytes) -> tuple[int, int] | None:
    if len(raw) >= 24 and raw[:8] == b"\x89PNG\r\n\x1a\n" and raw[12:16] == b"IHDR":
        return struct.unpack(">II", raw[16:24])
    if Image is not None:
        try:
            with _open_image_checked(raw) as im:
                return im.size
        except _IMAGE_ERRORS:
            return None
    return None


def _check_image_size(
    zf: ZipFile,
    name: str,
    expected: tuple[int, int],
    label: str,
    warnings: list[str],
    budget: _AuditBudget | None = None,
):
    if Image is None:
        return
    try:
        zf.getinfo(name)
    except KeyError:
        return
    try:
        raw = _safe_read(zf, name, MAX_IMAGE_BYTES, budget, label=label)
        with _open_image_checked(raw) as im:
            if im.size != expected:
                warnings.append(f"[{label}] {name} 尺寸为 {im.size[0]}×{im.size[1]}，建议 {expected[0]}×{expected[1]}")
    except _BudgetExceededError:
        raise
    except Exception as exc:
        warnings.append(f"[{label}] 无法读取图片尺寸（{name}）：{exc}")


def _color_base_name(name: str) -> str:
    m = COLOR_VER_RE.match(name)
    return m.group(1) if m else name


def _audit_fancy_icons(
    zf: ZipFile,
    label: str,
    errors: list[str],
    *,
    is_miui: bool = False,
    budget: _AuditBudget | None = None,
) -> int:
    inames = zf.namelist()
    dirs = [n for n in inames if n.startswith("fancy_icons/") and n.endswith("/")]
    files = [n for n in inames if n.startswith("fancy_icons/") and not n.endswith("/")]
    if not dirs and not files:
        return 0
    for d in dirs:
        if not any(f.startswith(d) for f in files):
            errors.append(f"[{label}] 禁止包含空的动态图标目录：{d}")
    groups = sorted({n.split("/")[1] for n in files if len(n.split("/")) >= 3})
    if "fancy_icons/" in dirs and not groups:
        errors.append(f"[{label}] 禁止包含空的 fancy_icons/ 目录")
    for grp in groups:
        prefix = f"fancy_icons/{grp}/"
        grp_files = [f for f in files if f.startswith(prefix)]
        pngs = [f for f in grp_files if f.endswith(".png")]
        if not pngs:
            errors.append(f"[{label}] 动态图标目录缺少 PNG 资源：{prefix}")
        manifest = prefix + "manifest.xml"
        if manifest not in grp_files:
            errors.append(f"[{label}] 动态图标目录缺少 manifest.xml：{prefix}")
        else:
            raw_manifest = _safe_read(zf, manifest, MAX_XML_BYTES, budget, label=label)
            root = _parse_xml_bytes(raw_manifest, manifest, label, errors)
            if root is not None and root.tag != "Icon":
                errors.append(f"[{label}] 动态图标 manifest.xml 根节点须为 <Icon>：{manifest} -> <{root.tag}>")
            elif root is not None:
                if is_miui:
                    ver = (root.get("version") or "").strip()
                    if ver != "2":
                        errors.append(f"[{label}] 小米动态图标 manifest.xml 须声明 version=\"2\"：{manifest} -> {ver or '<空>'}")
                    if (root.get("screenWidth") or "").strip() != "1080":
                        errors.append(f"[{label}] 小米动态图标 manifest.xml 须声明 screenWidth=\"1080\"：{manifest}")
                    if (root.get("resDensity") or "").strip() != "480":
                        errors.append(f"[{label}] 小米动态图标 manifest.xml 须声明 resDensity=\"480\"：{manifest}")
                    for dim_attr in ("width", "height"):
                        raw_dim = (root.get(dim_attr) or "").strip()
                        try:
                            if int(raw_dim) <= 0:
                                raise ValueError
                        except ValueError:
                            errors.append(f"[{label}] 动态图标 manifest.xml 缺少有效 {dim_attr}：{manifest}")
                    broadcast_actions = {el.get("action") for el in root.findall(".//BroadcastBinder") if el.get("action")}
                    if grp in ("com.android.calendar", "com.xiaomi.calendar"):
                        for req_act in (
                            "android.intent.action.TIME_SET",
                            "android.intent.action.DATE_CHANGED",
                            "android.intent.action.TIMEZONE_CHANGED",
                        ):
                            if req_act not in broadcast_actions:
                                errors.append(f"[{label}] 动态日历缺少广播绑定 {req_act}：{manifest}")
                    elif grp in ("com.android.deskclock", "com.miui.deskclock"):
                        for req_act in (
                            "android.intent.action.TIME_SET",
                            "android.intent.action.TIMEZONE_CHANGED",
                        ):
                            if req_act not in broadcast_actions:
                                errors.append(f"[{label}] 动态时钟缺少广播绑定 {req_act}：{manifest}")
                if grp in ("com.miui.weather2", "com.miui.weather"):
                    raw_xml = raw_manifest.decode("utf-8", errors="ignore")
                    temp_vars = [el for el in root.findall(".//Variable") if el.get("column") == "temperature"]
                    for el in temp_vars:
                        if el.get("type") != "string":
                            errors.append(f"[{label}] temperature 绑定须为 type=\"string\" 以兼容带单位字符串（避免 NumberFormatException 变 0）：{manifest}")
                    str_names = {
                        el.get("name")
                        for el in (*root.findall(".//Variable"), *root.findall("./Var"))
                        if el.get("type") == "string" and el.get("name")
                    }
                    for name in sorted(str_names):
                        if re.search(rf"#{re.escape(name)}\b", raw_xml):
                            errors.append(f"[{label}] string 变量 {name} 不可用 #{name} 数值引用：{manifest}")
                    uris = {el.get("uri") for el in root.findall(".//ContentProviderBinder")}
                    for req_uri in ("content://weather/actualWeatherData/4", "content://weather/actualWeatherData/1"):
                        if req_uri not in uris:
                            errors.append(f"[{label}] 动态天气缺少数据源 {req_uri}：{manifest}")
                    if "textExp=\"@weather_temp_clean+'°'\"" not in raw_xml or 'visibility="#has_weather_temp"' not in raw_xml:
                        errors.append(f"[{label}] 动态天气温度须用 @weather_temp_clean+'°' 与 #has_weather_temp 显隐守卫：{manifest}")
                    w_pic = next((el for el in root.findall("./Var") if el.get("name") == "weather_pic"), None)
                    if w_pic is not None:
                        expr = w_pic.get("expression") or ""
                        if "eq(#weather_type,9),5" not in expr:
                            errors.append(f"[{label}] weather_type=9（大雨）须映射为 5：{manifest}")
                        if "eq(#weather_type,25),4" not in expr:
                            errors.append(f"[{label}] weather_type=25（冻雨）须映射为 4：{manifest}")
                    pill_rect = root.find("./Rectangle")
                    temp_text = root.find("./Text")
                    font_entry = prefix + "digits.ttf"
                    if (pill_rect is not None and temp_text is not None and font_entry in grp_files
                            and ImageFont is not None and ImageDraw is not None and Image is not None):
                        try:
                            ts = int(float(temp_text.get("size") or "0"))
                            pw = int(float(pill_rect.get("w") or "0"))
                            if 0 < ts <= MAX_FONT_SIZE:
                                font_bytes = _safe_read(zf, font_entry, MAX_FONT_BYTES, budget, label=label)
                                font = ImageFont.truetype(BytesIO(font_bytes), ts)
                                dr = ImageDraw.Draw(Image.new("RGBA", (1, 1)))
                                max_w = max(
                                    max(float(dr.textbbox((0, 0), s, font=font)[2] - dr.textbbox((0, 0), s, font=font)[0]),
                                        float(font.getlength(s)))
                                    for s in ("-28°", "100°", "-10°")
                                )
                                if pw > 0 and max_w > pw:
                                    errors.append(f"[{label}] 天气温度胶囊宽 {pw}px 小于最宽字形 {max_w:.1f}px：{manifest}")
                        except _BudgetExceededError:
                            raise
                        except (OSError, ValueError):
                            pass
        if grp in ("com.android.calendar", "com.xiaomi.calendar") and (prefix + "calendar_d_1.png") in grp_files:
            missing_days = [f"calendar_d_{d}.png" for d in range(1, 32) if (prefix + f"calendar_d_{d}.png") not in grp_files]
            if missing_days:
                errors.append(f"[{label}] 动态日历缺少切片（前 5 项）：{prefix} -> {', '.join(missing_days[:5])}")
        if grp in ("com.android.deskclock", "com.miui.deskclock"):
            for req_hand in ("clock_hour.png", "clock_minute.png"):
                if (prefix + req_hand) not in grp_files:
                    errors.append(f"[{label}] 动态时钟缺少指针：{prefix}{req_hand}")
    if is_miui:
        if "com.android.deskclock" in groups and "com.miui.deskclock" not in groups:
            errors.append(f"[{label}] 含 com.android.deskclock 动态时钟但缺少别名 fancy_icons/com.miui.deskclock/")
        if "com.miui.weather2" in groups and "com.miui.weather" not in groups:
            errors.append(f"[{label}] 含 com.miui.weather2 动态天气但缺少别名 fancy_icons/com.miui.weather/")
    return len(groups)


def _audit_miui_dynamic_flag(icons: ZipFile, tc: ET.Element | None, label: str,
                             errors: list[str], metrics: dict, *, is_miui: bool = False,
                             budget: _AuditBudget | None = None):
    groups = _audit_fancy_icons(icons, label, errors, is_miui=is_miui, budget=budget)
    metrics["dynamic_icons"] = groups
    if tc is None:
        return
    use_dyn = None
    for cfg in tc.findall("Config"):
        if cfg.get("name") == "UseDynamicIcon":
            use_dyn = (cfg.get("value") or "").strip().lower()
            break
    if use_dyn is not None:
        expected = "true" if groups > 0 else "false"
        if use_dyn != expected:
            errors.append(f"[{label}] transform_config.xml UseDynamicIcon={use_dyn} 与 fancy_icons 组数 {groups} 不一致")


def _audit_hw_dynamic_icons(outer: ZipFile, icons: ZipFile, fmt: str, label: str,
                            errors: list[str], warnings: list[str], metrics: dict,
                            budget: _AuditBudget | None = None):
    inames = icons.namelist()
    dirs = [n for n in inames if n.startswith("dynamic_icons/") and n.endswith("/")]
    files = [n for n in inames if n.startswith("dynamic_icons/") and not n.endswith("/")]
    for d in dirs:
        if not any(f.startswith(d) for f in files):
            errors.append(f"[{label}:icons] 禁止包含空的动态图标目录：{d}")
    groups = sorted({n.split("/")[1] for n in files if len(n.split("/")) >= 3})
    metrics["dynamic_icons"] = len(groups)
    allowed_pkgs = {
        "com.android.calendar",
        "com.hihonor.calendar" if fmt == "hnt" else "com.huawei.calendar",
        "com.hihonor.deskclock" if fmt == "hnt" else "com.huawei.deskclock",
        "com.hihonor.android.totemweather" if fmt == "hnt" else "com.huawei.android.totemweather",
    }
    if fmt == "hnt":
        allowed_pkgs.add("com.huawei.deskclock")
    for grp in groups:
        if grp not in allowed_pkgs:
            errors.append(f"[{label}:icons] 非预期动态图标包目录：dynamic_icons/{grp}/")
        prefix = f"dynamic_icons/{grp}/"
        grp_files = {f[len(prefix):] for f in files if f.startswith(prefix)}
        if grp in ("com.android.calendar", "com.huawei.calendar", "com.hihonor.calendar"):
            if "calendar1.png" in grp_files:
                missing_days = [f"calendar{d}.png" for d in range(1, 32) if f"calendar{d}.png" not in grp_files]
                if missing_days:
                    errors.append(f"[{label}:icons] 动态日历缺少切片（前 5 项）：{prefix} -> {', '.join(missing_days[:5])}")
                missing_masks = [f"day{wd}_{lang}.png" for lang in ("ch", "en") for wd in range(1, 8)
                                 if f"day{wd}_{lang}.png" not in grp_files]
                if missing_masks:
                    errors.append(f"[{label}:icons] 动态日历缺少透明星期遮罩（前 5 项）：{prefix} -> {', '.join(missing_masks[:5])}")
            elif "ic_calendar_background.png" not in grp_files:
                errors.append(f"[{label}:icons] 动态日历缺少 ic_calendar_background.png 或 calendar1..31.png：{prefix}")
        elif grp in ("com.huawei.deskclock", "com.hihonor.deskclock", "com.android.deskclock"):
            if "ic_deskclock_background.png" in grp_files:
                errors.append(f"[{label}:icons] 动态时钟不应输出非官方 ic_deskclock_background.png：{prefix}")
            for req in ("ic_deskclock_dial.png", "ic_deskclock_hour.png", "ic_deskclock_minute.png"):
                if req not in grp_files:
                    errors.append(f"[{label}:icons] 动态时钟图层不完整，缺少：{prefix}{req}")
        elif grp in ("com.huawei.android.totemweather", "com.hihonor.android.totemweather"):
            state_pngs = {fn for fn in grp_files if fn.endswith(".png") and fn != "ic_weather_background.png"}
            if state_pngs:
                missing_w = [fn for fn in HW_WEATHER_FILES if fn not in grp_files]
                if missing_w:
                    errors.append(f"[{label}:icons] 动态天气缺少状态图（前 5 项）：{prefix} -> {', '.join(missing_w[:5])}")
                if fmt == "hwt" and Image is not None:
                    for fn in sorted(state_pngs):
                        raw_state = _safe_read(icons, prefix + fn, MAX_IMAGE_BYTES, budget, label=f"{label}:icons")
                        with _open_image_checked(raw_state) as im:
                            alpha = im.convert("RGBA").split()[3]
                            hist = alpha.histogram()
                            cov = sum(hist[128:]) / float(im.size[0] * im.size[1])
                            if cov < 0.45:
                                warnings.append(f"[{label}:icons] 华为动态天气图不透明覆盖率偏低（{cov:.2f}）：{prefix}{fn}")
            if "ic_weather_background.png" in grp_files:
                if fmt == "hwt":
                    errors.append(f"[{label}:icons] 华为 HWT 官方规格不含 ic_weather_background.png：{prefix}")
                elif Image is not None:
                    raw_bg = _safe_read(icons, prefix + "ic_weather_background.png", MAX_IMAGE_BYTES, budget, label=f"{label}:icons")
                    with _open_image_checked(raw_bg) as im:
                        if im.convert("RGBA").split()[3].getbbox() is None:
                            errors.append(f"[{label}:icons] 动态天气禁止输出全透明 ic_weather_background.png：{prefix}")
    for f in files:
        if f.endswith(".png"):
            raw = _safe_read(icons, f, MAX_IMAGE_BYTES, budget, label=f"{label}:icons")
            sz = _png_size(raw)
            is_hw_hand = fmt == "hwt" and f.endswith((
                "/ic_deskclock_hour.png", "/ic_deskclock_minute.png", "/ic_deskclock_second.png",
            ))
            if is_hw_hand:
                if sz != (18, 192):
                    errors.append(f"[{label}:icons] 华为动态时钟指针尺寸须严格为 18×192：{f} -> {sz}")
                elif Image is not None:
                    with _open_image_checked(raw) as im:
                        alpha = im.convert("RGBA").split()[3]
                        w_im, h_im = im.size
                        left_hit = any(alpha.getpixel((0, y)) > 8 for y in range(h_im))
                        right_hit = any(alpha.getpixel((w_im - 1, y)) > 8 for y in range(h_im))
                        if left_hit or right_hit:
                            errors.append(f"[{label}:icons] 华为动态时钟指针边缘存在裁切像素：{f} (left={left_hit}, right={right_hit})")
            elif sz != (192, 192):
                errors.append(f"[{label}:icons] 动态图标 PNG 尺寸须为 192×192：{f} -> {sz}")
            elif fmt == "hnt" and Image is not None:
                with _open_image_checked(raw) as im:
                    bbox = im.convert("RGBA").split()[3].getbbox()
                    if bbox and (bbox[0] < 1 or bbox[1] < 1 or bbox[2] > 191 or bbox[3] > 191):
                        errors.append(f"[{label}:icons] HNT 动态图标边缘存在裁切：{f} -> {bbox}")
    launcher_name = "com.hihonor.android.launcher" if fmt == "hnt" else "com.huawei.android.launcher"
    if launcher_name in outer.namelist():
        lz = _open_nested(outer, launcher_name, label, errors, budget)
        if lz is not None:
            with lz:
                root = _parse_xml(lz, "theme.xml", f"{label}:{launcher_name}", errors, budget)
                if root is not None:
                    if root.tag != "resources":
                        errors.append(f"[{label}:{launcher_name}] theme.xml 根节点须为 <resources>，实际为 <{root.tag}>")
                    color_names = {el.get("name") for el in root.findall("color")}
                    for ck in ("calendar_dynamic", "calendar_dynamic_date", "calendar_dynamic_shadow"):
                        if ck not in color_names:
                            errors.append(f"[{label}:{launcher_name}] theme.xml 缺少 {ck}")
                is_icon_only = "com.android.systemui" not in outer.namelist()
                if fmt == "hwt" and is_icon_only and "night/theme.xml" in lz.namelist():
                    errors.append(f"[{label}:{launcher_name}] 纯图标 HWT 桌面模块禁止包含 night/theme.xml")
                if fmt == "hnt" and "night/theme.xml" in lz.namelist():
                    night = _parse_xml(lz, "night/theme.xml", f"{label}:{launcher_name}", errors, budget)
                    if night is not None and night.tag != "resources":
                        errors.append(f"[{label}:{launcher_name}] night/theme.xml 根节点须为 <resources>，实际为 <{night.tag}>")


FULL_THEME_MODULE_NAMES = (
    "assets",
    "lockscreen",
    "aod",
    "clock_2x4",
    "clock_2x2",
    "clock_1x2",
    "com.android.systemui",
    "com.huawei.mediacontroller",
    "miui.systemui.plugin",
    "com.vivo.systemuiplugin",
    "com.miui.securitycenter",
    "com.android.settings",
    "com.android.contacts",
    "com.huawei.contacts",
    "com.hihonor.contacts",
    "com.android.incallui",
    "com.android.mms",
    "com.hihonor.mms",
    "com.huawei.deskclock",
    "com.huawei.calendar",
    "com.huawei.notepad",
    "com.huawei.filemanager",
    "com.huawei.calculator",
    "com.huawei.photos",
    "com.hihonor.filemanager",
    "com.hihonor.deskclock",
    "com.hihonor.calendar",
    "com.hihonor.notepad",
    "com.hihonor.calculator",
    "com.hihonor.weather",
    "com.hihonor.browser",
    "com.hihonor.music",
    "com.hihonor.phone.recorder",
    "com.hihonor.photos",
    "com.hihonor.systemmanager",
    "com.hihonor.phoneservice",
    "com.hihonor.health",
    "com.hihonor.magichome",
    "com.hihonor.parentcontrol",
    "com.hihonor.assistant",
    "com.android.systemui.notification",
    "com.android.systemui.status",
    "com.coloros.alarmclock",
    "com.coloros.calculator",
    "com.coloros.calendar",
    "com.coloros.filemanager",
    "com.coloros.note",
    "com.coloros.weather2",
    "com.coloros.phonemanager",
    "com.coloros.gallery3d",
    "com.coloros.soundrecorder",
    "com.heytap.music",
    "com.heytap.browser",
    "com.coloros.compass2",
    "com.oplus.battery",
    "com.oplus.notificationmanager",
    "com.android.phone",
    "com.android.server.telecom",
    "com.huawei.phone.recorder",
    "com.android.soundrecorder",
    "com.android.dialer",
    "com.android.camera",
    "com.android.filemanager",
    "com.android.fileexplorer",
    "com.android.BBKClock",
    "com.android.deskclock",
    "com.android.calendar",
    "com.android.bbkcalculator",
    "com.miui.calculator",
    "com.miui.notes",
    "com.miui.weather2",
    "com.miui.player",
    "com.android.browser",
    "com.miui.compass",
    "com.miui.packageinstaller",
    "com.android.thememanager",
    "com.miui.gallery",
    "com.miui.powerkeeper",
    "com.android.packageinstaller",
    "com.vivo.notes",
    "com.android.notes",
    "com.vivo.gallery",
    "com.vivo.browser",
    "com.vivo.compass",
    "com.android.bbkmusic",
    "com.bbk.calendar",
    "com.vivo.soundrecorder",
    "com.android.bbksoundrecorder",
    "com.iqoo.secure",
    "com.vivo.imanager",
    "com.vivo.puresearch",
    "com.vivo.timerwidget",
    "com.vivo.dream.clock",
    "com.vivo.widget.calendar",
    "com.vivo.dream.music",
    "com.vivo.widget.cleanspeed",
    "com.vivo.countdownwidget",
    "com.vivo.devicepower",
    "com.vivo.widget.gallery",
    "com.vivo.musicwidgetmix",
    "com.vivo.widgetweather",
    "com.vivo.doubletimezoneclock",
    "com.vivo.widget.timemanager",
    "com.vivo.card",
    "com.vivo.wallet",
    "com.vivo.weather",
    "com.vivo.originui.aar",
    "com.vivo.originui",
    "originui",
    "com.miui.home",
    "com.miui.fliphome",
    "framework-miui-res",
    "framework-res-hwext",
    "framework-res-hnext",
    "com.huawei.android.launcher",
    "com.hihonor.android.launcher",
    "com.bbk.launcher2",
    "vivo",
    "com.android.launcher",
    "framework-res",
)


def _audit_nested_zip_contents(
    zf: ZipFile,
    label: str,
    fmt: str,
    errors: list[str],
    metrics: dict,
    depth: int = 0,
    budget: _AuditBudget | None = None,
):
    mnames = zf.namelist()
    if not mnames:
        errors.append(f"[{label}] 完整主题模块 ZIP 为空")
        return
    for entry_name in mnames:
        if entry_name.endswith("/"):
            continue
        if entry_name.lower().endswith(".9.png"):
            has_nptc = b"npTc" in _safe_read(zf, entry_name, MAX_IMAGE_BYTES, budget, label=label)
            if fmt == "itz":
                if has_nptc:
                    if entry_name.startswith("res/drawable-sw360dp-"):
                        metrics["sw360dp_nptc"] = metrics.get("sw360dp_nptc", 0) + 1
                    else:
                        metrics["binary_nptc"] = metrics.get("binary_nptc", 0) + 1
                        errors.append(f"[{label}] 检测到二进制 npTc 点九图（OriginOS 6/7 会拒载整包）：{entry_name}")
            elif fmt in ("mtz", "hwt", "hnt", "theme"):
                if not has_nptc:
                    errors.append(f"[{label}] 编译态 .9.png 缺少 npTc 块：{entry_name}")
        if entry_name.endswith(".xml"):
            _parse_xml(zf, entry_name, label, errors, budget)
        elif depth < 2 and entry_name.lower().endswith((".itz", ".zip")):
            sub = _open_nested(zf, entry_name, label, errors, budget)
            if sub is not None:
                with sub:
                    _audit_nested_zip_contents(sub, f"{label}:{entry_name}", fmt, errors, metrics, depth + 1, budget)


FORBIDDEN_CC_PLUGIN_PREFIXES = (
    "vivo_super_qs_",
    "vivo_quick_settings_",
    "vivo_qs_focus_mode_",
    "qs_control_center_music_icon_",
)

QS_BATTERY_COLOR_KEYS = frozenset({
    "vivo_qs_battery_default_color",
    "vivo_qs_battery_click_color",
    "vivo_qs_battery_default_theme_bg_color",
    "vivo_qs_battery_default_theme_fill_color",
    "vivo_qs_battery_default_theme_bg_active_color",
    "vivo_qs_battery_default_theme_fill_active_color",
    "vivo_qs_battery_black_theme_bg_color",
    "vivo_qs_battery_black_thme_fill_color",
    "vivo_qs_battery_black_theme_bg_active_color",
    "vivo_qs_battery_black_thme_fill_active_color",
    "vivo_qs_battery_spring_theme_bg_color",
    "vivo_qs_battery_spring_thme_fill_color",
    "vivo_qs_battery_spring_theme_bg_active_color",
    "vivo_qs_battery_spring_thme_fill_active_color",
    "vivo_qs_battery_merge_normal_bg_color",
    "vivo_qs_battery_merge_normal_fill_color",
    "vivo_qs_battery_merge_dark_bg_color",
    "vivo_qs_battery_merge_dark_fill_color",
    "vivo_qs_battery_merge_bg_active_color",
    "vivo_qs_battery_merge_fill_active_color",
})


MIUI_CONTACTS_DUALSIM_9P = (
    "dialer_btn_call_sim1_bg.9.png",
    "dialer_btn_call_sim2_bg.9.png",
    "dialer_background_new.9.png",
)

MIUI_CONTACTS_V17_PNGS = (
    "dialer_btn_call_bg.png",
    "sim1_new.png",
    "sim2_new.png",
)

MIUI_PLUGIN_V17_CARD_9P = (
    "qs_card_background_enabled.9.png",
    "qs_card_background_disabled.9.png",
    "qs_card_background_unavailable.9.png",
    "qs_mini_card_background_enabled.9.png",
    "qs_mini_card_background_disabled.9.png",
    "external_entry_background.9.png",
    "tf_panel_background.9.png",
    "tf_slider_background.9.png",
)

MIUI_PLUGIN_V17_PNGS = (
    "qs_background_restricted.png",
    "qs_background_unavailable.png",
    "ic_qs_tile_mark_add.png",
    "ic_qs_tile_mark_remove.png",
)

MIUI_SYSUI_HOLLOW_BATTERY = (
    ("hollow_battery_meter_radius.png", (105, 75)),
    ("hollow_battery_meter_normal.png", (105, 75)),
    ("hollow_battery_meter_normal_dark.png", (105, 75)),
    ("hollow_battery_meter_normal_tint.png", (105, 75)),
    ("hollow_battery_meter_progress_normal.png", (105, 75)),
    ("hollow_battery_meter_charging.png", (30, 75)),
    ("hollow_battery_meter_quick_charging.png", (30, 75)),
)

MIUI_SYSUI_TRISTATE_ICONS = (
    ("stat_sys_wifi_signal_3", (60, 60)),
    ("stat_sys_signal_4", (61, 60)),
    ("stat_sys_signal_vonr_vo5g", (54, 60)),
    ("stat_sys_signal_satellite_null", (61, 60)),
)

COLOR_OS17_ALL_OR_NOTHING_SIGNAL = frozenset({
    "stat_signal_noservice_lte_os17.png",
    *(f"stat_signal_signal_lte_single_{i}_os17.png" for i in range(5)),
    *(f"stat_signal_lte_signal_stacked_primary_{i}.png" for i in range(5)),
    "stat_signal_lte_signal_stacked_primary_noservice.png",
    *(f"stat_signal_lte_signal_stacked_secondary_{i}.png" for i in range(5)),
})

VIVO_CLONE_FLAG_EXPECTED = (
    ("launcher/clone_flag_normal.png", (256, 256)),
    ("launcher/clone_flag_normal_1_2_b_s0_1x2.png", (320, 752)),
    ("launcher/clone_flag_normal_2_1_b_s0_2x1.png", (752, 320)),
    ("launcher/clone_flag_normal_2_2_b_s0_2x2.png", (752, 752)),
)


def _expected_miui_adapters(ui_num: int) -> tuple[str, ...]:
    if ui_num <= 14:
        return ("2.0",)
    if ui_num <= 16:
        return ("3.0", "3.1")
    return ("3.2", "3.3")


def _audit_full_theme_modules(outer: ZipFile, names: list[str], fmt: str, label: str,
                              errors: list[str], metrics: dict,
                              budget: _AuditBudget | None = None):
    name_set = set(names)
    checked = 0
    is_mtz_full = fmt == "mtz" and any(
        m in name_set for m in ("lockscreen", "miui.systemui.plugin", "com.android.systemui", "com.miui.securitycenter")
    )
    is_hwt_full = fmt == "hwt" and ("framework-res-hwext" in name_set or "com.android.systemui" in name_set)
    is_hnt_full = fmt == "hnt" and ("framework-res-hnext" in name_set or "com.android.systemui" in name_set)
    is_color_full = fmt == "theme" and "assets" in name_set

    if is_mtz_full:
        for req_mod in (
            "miui.systemui.plugin", "com.miui.securitycenter", "framework-res",
            "com.miui.fliphome",
            "clock_2x4", "clock_2x2", "com.android.deskclock", "com.miui.calculator",
            "com.android.calendar", "com.miui.notes", "com.miui.weather2",
            "com.android.fileexplorer", "com.android.thememanager", "com.miui.gallery",
            "com.miui.powerkeeper",
        ):
            if req_mod not in name_set:
                errors.append(f"[{label}] MTZ 完整主题缺少官方模块：{req_mod}")
    elif is_hwt_full:
        for req_mod in (
            "framework-res-hwext", "com.huawei.android.launcher", "com.android.contacts",
            "com.android.mms", "com.android.incallui", "com.android.phone",
            "com.android.server.telecom", "com.huawei.phone.recorder", "com.huawei.mediacontroller",
        ):
            if req_mod not in name_set:
                errors.append(f"[{label}] HWT 完整主题缺少官方模块：{req_mod}")
        for req_prev in (
            "preview-foldable/cover.jpg",
            "preview-foldable/preview_icons_0.jpg",
            "preview-tablet/cover.jpg",
        ):
            if req_prev not in name_set:
                errors.append(f"[{label}] HWT 完整主题缺少折叠屏/平板预览：{req_prev}")
    elif is_hnt_full:
        for req_mod in (
            "framework-res-hnext", "com.hihonor.contacts", "com.hihonor.mms",
            "com.android.incallui", "com.hihonor.notepad", "com.android.systemui.notification",
            "com.android.phone", "com.android.server.telecom", "com.hihonor.phone.recorder",
            "com.hihonor.photos", "com.hihonor.systemmanager", "com.hihonor.phoneservice",
            "com.hihonor.health", "com.hihonor.magichome", "com.hihonor.parentcontrol",
            "com.hihonor.assistant", "com.android.systemui.status",
        ):
            if req_mod not in name_set:
                errors.append(f"[{label}] HNT 完整主题缺少官方模块：{req_mod}")
        if "com.android.settings" in name_set:
            errors.append(f"[{label}] HNT 完整主题不应包含 com.android.settings 模块")
    elif is_color_full:
        for req_mod in (
            "assets", "com.android.launcher", "com.android.incallui", "com.coloros.alarmclock",
            "com.coloros.calculator", "com.coloros.calendar", "com.coloros.filemanager",
            "com.coloros.note", "com.coloros.weather2", "com.coloros.phonemanager",
            "com.coloros.gallery3d", "com.oplus.battery", "com.oplus.notificationmanager",
        ):
            if req_mod not in name_set:
                errors.append(f"[{label}] ColorOS 完整主题缺少官方模块：{req_mod}")

    if is_hwt_full or is_hnt_full:
        if "unlock/theme.xml" in name_set:
            ut_raw = _safe_read(outer, "unlock/theme.xml", MAX_XML_BYTES, budget, label=label).decode("utf-8", errors="ignore")
            if 'dynamicPath="lockscreen"' not in ut_raw:
                errors.append(f"[{label}] v11 动态锁屏 unlock/theme.xml 缺少 dynamicPath=\"lockscreen\"")
        if "unlock/lockscreen/manifest.xml" not in name_set:
            errors.append(f"[{label}] v11 动态锁屏缺少 unlock/lockscreen/manifest.xml")
        else:
            raw_ls = _safe_read(outer, "unlock/lockscreen/manifest.xml", MAX_XML_BYTES, budget, label=label)
            lroot = _parse_xml_bytes(raw_ls, "unlock/lockscreen/manifest.xml", label, errors)
            if lroot is not None:
                ltxt = raw_ls.decode("utf-8", errors="ignore")
                if "clock_mode" not in ltxt or "#battery_level" not in ltxt:
                    errors.append(f"[{label}] unlock/lockscreen/manifest.xml 缺少 clock_mode 或 #battery_level")

    color_editor_num = 0
    if is_color_full and "themeInfo.xml" in name_set:
        troot = _parse_xml(outer, "themeInfo.xml", label, errors, budget)
        if troot is not None:
            try:
                color_editor_num = int((troot.findtext("EditorVersion") or "").strip())
            except ValueError:
                color_editor_num = 0

    for mod in FULL_THEME_MODULE_NAMES:
        if mod not in name_set:
            continue
        # Skip legacy empty com.miui.home shell in icon-only MTZ packages.
        if mod == "com.miui.home" and outer.getinfo(mod).file_size <= 22:
            continue
        mz = _open_nested(outer, mod, label, errors, budget)
        if mz is None:
            continue
        with mz:
            mnames = mz.namelist()
            _audit_nested_zip_contents(mz, f"{label}:{mod}", fmt, errors, metrics, budget=budget)
            if is_mtz_full and mod not in ("lockscreen", "aod", "clock_2x4", "clock_2x2", "clock_1x2"):
                tv_day = None
                tv_night = None
                if "theme_values.xml" in mnames:
                    tv_day = _parse_xml(mz, "theme_values.xml", f"{label}:{mod}", errors, budget)
                    if tv_day is not None and tv_day.get("template") != "LightTemplate":
                        errors.append(f"[{label}:{mod}] theme_values.xml 缺少 template=\"LightTemplate\"")
                if "nightmode/theme_values.xml" in mnames:
                    tv_night = _parse_xml(mz, "nightmode/theme_values.xml", f"{label}:{mod}", errors, budget)
                    if tv_night is not None and tv_night.get("template") != "DarkTemplate":
                        errors.append(f"[{label}:{mod}] nightmode/theme_values.xml 缺少 template=\"DarkTemplate\"")
                mname_set = set(mnames)
                if mod == "com.android.contacts":
                    for fn in MIUI_CONTACTS_DUALSIM_9P:
                        for pfx in ("res/drawable-xxhdpi/", "nightmode/res/drawable-xxhdpi/"):
                            if (pfx + fn) not in mname_set:
                                errors.append(f"[{label}:{mod}] 缺少双卡/拨号 9-patch 资源：{pfx}{fn}")
                    for fn in MIUI_CONTACTS_V17_PNGS:
                        for pfx in ("res/drawable-xxhdpi/", "nightmode/res/drawable-xxhdpi/"):
                            if (pfx + fn) not in mname_set:
                                errors.append(f"[{label}:{mod}] 缺少 v17 拨号资源：{pfx}{fn}")
                    for xml_name, tv_root in (("theme_values.xml", tv_day), ("nightmode/theme_values.xml", tv_night)):
                        if tv_root is not None:
                            int_keys = {el.get("name") for el in tv_root.findall("integer") if el.get("name")}
                            if "miuix_navigator_default_color_mode" not in int_keys:
                                errors.append(f"[{label}:{mod}] {xml_name} 缺少 miuix_navigator_default_color_mode")
                elif mod == "miui.systemui.plugin":
                    for fn in MIUI_PLUGIN_V17_CARD_9P:
                        for pfx in ("res/drawable-xxhdpi/", "nightmode/res/drawable-xxhdpi/"):
                            if (pfx + fn) not in mname_set:
                                errors.append(f"[{label}:{mod}] 缺少 v17 控制中心卡片 9-patch：{pfx}{fn}")
                    for fn in MIUI_PLUGIN_V17_PNGS:
                        for pfx in ("res/drawable-xxhdpi/", "nightmode/res/drawable-xxhdpi/"):
                            if (pfx + fn) not in mname_set:
                                errors.append(f"[{label}:{mod}] 缺少 v17 控制中心状态图：{pfx}{fn}")
                elif mod == "com.miui.fliphome":
                    for req_xml in ("theme_values.xml", "nightmode/theme_values.xml"):
                        if req_xml not in mname_set:
                            errors.append(f"[{label}:{mod}] 外屏模块缺少 {req_xml}")
                    for pfx in ("res/drawable-xxhdpi/", "nightmode/res/drawable-xxhdpi/"):
                        if (pfx + "fliphome_card_bg.9.png") not in mname_set:
                            errors.append(f"[{label}:{mod}] 外屏模块缺少 {pfx}fliphome_card_bg.9.png")
                elif mod == "com.miui.home":
                    for bad_folder in ("folder_background.png", "folder_icon_cover.png"):
                        for pfx in ("res/drawable-xxhdpi/", "nightmode/res/drawable-xxhdpi/"):
                            if (pfx + bad_folder) in mname_set:
                                errors.append(f"[{label}:{mod}] 禁止覆盖高级毛玻璃文件夹位图：{pfx}{bad_folder}")
                elif mod == "com.android.mms":
                    for xml_name, tv_root in (("theme_values.xml", tv_day), ("nightmode/theme_values.xml", tv_night)):
                        if tv_root is not None:
                            col_keys = {el.get("name") for el in tv_root.findall("color") if el.get("name")}
                            int_keys = {el.get("name") for el in tv_root.findall("integer") if el.get("name")}
                            if "recent_recipient_text_bg_color" not in col_keys:
                                errors.append(f"[{label}:{mod}] {xml_name} 缺少 recent_recipient_text_bg_color")
                            if "miuix_navigator_default_color_mode" not in int_keys:
                                errors.append(f"[{label}:{mod}] {xml_name} 缺少 miuix_navigator_default_color_mode")
                elif mod == "com.android.systemui":
                    for xml_name, tv_root in (("theme_values.xml", tv_day), ("nightmode/theme_values.xml", tv_night)):
                        if tv_root is not None:
                            bools = {el.get("name"): (el.text or "").strip().lower() for el in tv_root.findall("bool") if el.get("name")}
                            if bools.get("use_status_bar_tint") != "true":
                                errors.append(f"[{label}:{mod}] {xml_name} 缺少 use_status_bar_tint=true")
                    for fn, exp_sz in MIUI_SYSUI_HOLLOW_BATTERY:
                        for pfx in ("res/drawable-xxhdpi/", "nightmode/res/drawable-xxhdpi/"):
                            entry = pfx + fn
                            if entry not in mname_set:
                                errors.append(f"[{label}:{mod}] 缺少 HyperOS 3–4 镂空电池资源：{entry}")
                            else:
                                sz = _png_size(_safe_read(mz, entry, MAX_IMAGE_BYTES, budget, label=f"{label}:{mod}"))
                                if sz != exp_sz:
                                    errors.append(f"[{label}:{mod}] 镂空电池尺寸不符 {exp_sz}：{entry} -> {sz}")
                    for stem, exp_sz in MIUI_SYSUI_TRISTATE_ICONS:
                        for suf in ("", "_darkmode", "_tint"):
                            for pfx in ("res/drawable-xxhdpi/", "nightmode/res/drawable-xxhdpi/"):
                                entry = f"{pfx}{stem}{suf}.png"
                                if entry not in mname_set:
                                    errors.append(f"[{label}:{mod}] 缺少三态状态栏图标：{entry}")
                                else:
                                    sz = _png_size(_safe_read(mz, entry, MAX_IMAGE_BYTES, budget, label=f"{label}:{mod}"))
                                    if sz != exp_sz:
                                        errors.append(f"[{label}:{mod}] 状态栏图标尺寸不符 {exp_sz}：{entry} -> {sz}")
                    for notif_png in ("notification_dismiss_normal_bg.png", "btn_clear_all.png"):
                        for pfx in ("res/drawable-xxhdpi/", "nightmode/res/drawable-xxhdpi/"):
                            if (pfx + notif_png) not in mname_set:
                                errors.append(f"[{label}:{mod}] 缺少 v17 通知清除按钮图：{pfx}{notif_png}")
            elif is_hwt_full:
                if any(n.startswith("night/") or "/night/" in n for n in mnames):
                    errors.append(f"[{label}:{mod}] HWT 完整主题不应包含 night/ 目录")
                if "theme.xml" in mnames:
                    tx = _parse_xml(mz, "theme.xml", f"{label}:{mod}", errors, budget)
                    if tx is not None and tx.tag != "resources":
                        errors.append(f"[{label}:{mod}] theme.xml 根节点须为 <resources>，实际为 <{tx.tag}>")
                if mod == "com.android.mms" and "res/drawable-xxhdpi/v_bg_4.9.png" not in mnames:
                    errors.append(f"[{label}:{mod}] 缺少官方附件气泡图：res/drawable-xxhdpi/v_bg_4.9.png")
            elif is_hnt_full:
                tx = None
                ntx = None
                if "theme.xml" in mnames:
                    tx = _parse_xml(mz, "theme.xml", f"{label}:{mod}", errors, budget)
                    if tx is not None and tx.tag != "resources":
                        errors.append(f"[{label}:{mod}] theme.xml 根节点须为 <resources>，实际为 <{tx.tag}>")
                if "night/theme.xml" in mnames:
                    ntx = _parse_xml(mz, "night/theme.xml", f"{label}:{mod}", errors, budget)
                    if ntx is not None and ntx.tag != "resources":
                        errors.append(f"[{label}:{mod}] night/theme.xml 根节点须为 <resources>，实际为 <{ntx.tag}>")
                if tx is not None and ntx is not None:
                    day_keys = {el.get("name") for el in tx.findall("color") if el.get("name")}
                    night_keys = {el.get("name") for el in ntx.findall("color") if el.get("name")}
                    if day_keys != night_keys:
                        errors.append(f"[{label}:{mod}] night/theme.xml 色键与 theme.xml 不一致：缺 {sorted(day_keys - night_keys)[:5]} 多 {sorted(night_keys - day_keys)[:5]}")
                if any(n.startswith("night/res/drawable-") and n.lower().endswith(".png") for n in mnames):
                    errors.append(f"[{label}:{mod}] HNT 暗色图片须位于 res/drawable-night-xxhdpi/，禁用 night/res/drawable-*")
            elif is_color_full and mod == "assets":
                if "assets/colors.xml" in mnames:
                    errors.append(f"[{label}:assets] colors.xml 须位于子包根目录，禁止放在 assets/colors.xml")
                ctext = _safe_read(mz, "colors.xml", MAX_XML_BYTES, budget, label=f"{label}:assets").decode("utf-8", errors="ignore") if "colors.xml" in mnames else ""
                if "is_immersive_theme" not in ctext or "is_immsersive_theme" not in ctext:
                    errors.append(f"[{label}:assets] colors.xml 须同时包含 is_immersive_theme 与 is_immsersive_theme")
            elif is_color_full and mod == "com.android.contacts" and "assets/colors.xml" in mnames:
                croot = _parse_xml(mz, "assets/colors.xml", f"{label}:{mod}", errors, budget)
                if croot is not None and color_editor_num >= 17000:
                    c_ints = {el.get("name"): (el.text or "").strip() for el in croot.findall("integer") if el.get("name")}
                    if c_ints.get("contact_theme_version") != "0":
                        errors.append(f"[{label}:{mod}] ColorOS 17 assets/colors.xml 须含 contact_theme_version=0")
            elif is_color_full and mod == "com.android.systemui" and "assets/colors.xml" in mnames:
                croot = _parse_xml(mz, "assets/colors.xml", f"{label}:{mod}", errors, budget)
                if croot is not None:
                    qs_bool = {el.get("name"): (el.text or "").strip().lower() for el in croot.findall("bool")}
                    qs_cols = {el.get("name") for el in croot.findall("color") if el.get("name")}
                    qs_ints = {el.get("name"): (el.text or "").strip() for el in croot.findall("integer") if el.get("name")}
                    if qs_bool.get("status_bar_qs_icon_bg_drawable_global_theme") != "false":
                        errors.append(f"[{label}:{mod}] assets/colors.xml 须保留 status_bar_qs_icon_bg_drawable_global_theme=false")
                    if qs_bool.get("status_bar_qs_icon_tint_color") != "true":
                        errors.append(f"[{label}:{mod}] assets/colors.xml 须保留 status_bar_qs_icon_tint_color=true")
                    if "status_bar_qs_tile_icon_color_unavailable" not in qs_cols:
                        errors.append(f"[{label}:{mod}] assets/colors.xml 缺少 status_bar_qs_tile_icon_color_unavailable")
                    if "notification_scrim_bg_mask_color" in qs_cols:
                        errors.append(f"[{label}:{mod}] 禁止覆盖 notification_scrim_bg_mask_color（会破坏 OS17 流体/凝光控制中心）")
                    has_hbat = any("horizontal_battery" in n for n in mnames)
                    if not has_hbat:
                        if "oplus_stat_horizontal_battery_out_bg_mode" in qs_ints:
                            errors.append(f"[{label}:{mod}] 无横向电池图时不应输出已废弃的 oplus_stat_horizontal_battery_out_bg_mode")
                        for hb_key in (
                            "oplus_stat_horizontal_battery_frame_mode",
                            "oplus_stat_horizontal_battery_theme_mode",
                            "oplus_stat_horizontal_battery_out_progress_mode",
                            "oplus_stat_horizontal_battery_in_progress_mode",
                        ):
                            if qs_ints.get(hb_key) == "1":
                                errors.append(f"[{label}:{mod}] 无横向电池图时 {hb_key} 不得为 1")
                    has_clock_digits = any("aod_clock_num_" in n or "keyguard_clock_num_" in n for n in mnames)
                    if not has_clock_digits:
                        for ck_bool in (
                            "aod_clock_global_theme",
                            "keyguard_clock_global_theme_enable",
                            "configure_clock_widget_overall_theme_enabled",
                        ):
                            if qs_bool.get(ck_bool) == "true":
                                errors.append(f"[{label}:{mod}] 无 0–9 完整套图时 {ck_bool} 须为 false")
                sig_files = {
                    n[len("res/drawable-xxhdpi/"):]
                    for n in mnames
                    if n.startswith("res/drawable-xxhdpi/") and not n.endswith("/")
                }
                os17_hits = {
                    fn for fn in sig_files
                    if (fn.startswith("stat_signal_") and fn.endswith("_os17.png"))
                    or fn.startswith("stat_signal_lte_signal_stacked_")
                }
                if os17_hits:
                    missing_os17 = sorted(COLOR_OS17_ALL_OR_NOTHING_SIGNAL - sig_files)
                    if missing_os17:
                        errors.append(f"[{label}:{mod}] ColorOS 17 状态栏信号 17 枚全有全无组缺失（前 5 项）：{', '.join(missing_os17[:5])}")
            elif is_color_full and mod == "com.coloros.gallery3d" and "assets/colors.xml" in mnames:
                groot = _parse_xml(mz, "assets/colors.xml", f"{label}:{mod}", errors, budget)
                if groot is not None:
                    bad_slide = sorted(el.get("name") for el in groot.findall("color") if (el.get("name") or "").endswith("_sliding_up"))
                    if bad_slide:
                        errors.append(f"[{label}:{mod}] 不应覆盖 *_sliding_up 默认纯白色键：{bad_slide[:5]}")
            elif is_color_full and mod == "com.android.mms" and "assets/colors.xml" in mnames:
                mroot = _parse_xml(mz, "assets/colors.xml", f"{label}:{mod}", errors, budget)
                if mroot is not None:
                    m_keys = {el.get("name") for el in mroot.findall("color") if el.get("name")}
                    if "mms_color_link_out" not in m_keys:
                        errors.append(f"[{label}:{mod}] assets/colors.xml 缺少 mms_color_link_out")
            if is_hnt_full and mod == "com.hihonor.notepad":
                if "theme.xml" not in mnames:
                    errors.append(f"[{label}:{mod}] 缺少 theme.xml")
                else:
                    nproot = _parse_xml(mz, "theme.xml", f"{label}:{mod}", errors, budget)
                    if nproot is not None and len(nproot.findall("color")) < 15:
                        errors.append(f"[{label}:{mod}] theme.xml 配色键不足 15 个：{len(nproot.findall('color'))}")
            elif is_hnt_full and mod == "com.android.systemui.notification":
                if "theme.xml" not in mnames:
                    errors.append(f"[{label}:{mod}] 缺少 theme.xml")
                else:
                    nfroot = _parse_xml(mz, "theme.xml", f"{label}:{mod}", errors, budget)
                    if nfroot is not None:
                        nf_names = {el.get("name") for el in nfroot.findall("color") if el.get("name")}
                        if "hnnotification_center_theme_color" not in nf_names:
                            errors.append(f"[{label}:{mod}] theme.xml 缺少 hnnotification_center_theme_color")
                        if "magic_color_text_primary" not in nf_names:
                            errors.append(f"[{label}:{mod}] theme.xml 缺少 magic_color_text_primary")
            elif is_hnt_full and mod == "com.android.systemui.status":
                for req_st in (
                    "theme.xml",
                    "night/theme.xml",
                    "res/drawable-xxhdpi/stat_sys_wifi_signal_4.png",
                    "res/drawable-xxhdpi/stat_sys_wifi7_signal_4.png",
                ):
                    if req_st not in mnames:
                        errors.append(f"[{label}:{mod}] 缺少状态栏资源：{req_st}")
            elif is_mtz_full and mod == "lockscreen":
                if "advance/manifest.xml" not in mnames:
                    errors.append(f"[{label}:{mod}] 缺少 advance/manifest.xml")
                else:
                    mtxt = _safe_read(mz, "advance/manifest.xml", MAX_XML_BYTES, budget, label=f"{label}:{mod}").decode("utf-8", errors="ignore")
                    if "clock_mode" not in mtxt or "#battery_level" not in mtxt:
                        errors.append(f"[{label}:{mod}] advance/manifest.xml 缺少 clock_mode 或 #battery_level")
            elif is_mtz_full and mod in ("clock_2x4", "clock_2x2"):
                if "advance/manifest.xml" not in mnames:
                    errors.append(f"[{label}:{mod}] 缺少 advance/manifest.xml")
                else:
                    ctxt = _safe_read(mz, "advance/manifest.xml", MAX_XML_BYTES, budget, label=f"{label}:{mod}").decode("utf-8", errors="ignore")
                    if "widget_mode" not in ctxt:
                        errors.append(f"[{label}:{mod}] {mod} advance/manifest.xml 缺少 widget_mode")
            elif is_color_full and mod == "lockscreen":
                for rel_m in (
                    "advance/manifest.xml",
                    "advance/19x9/manifest.xml",
                    "advance/20x9/manifest.xml",
                    "advance/11x5/manifest.xml",
                ):
                    if rel_m not in mnames:
                        errors.append(f"[{label}:{mod}] ColorOS 锁屏缺少官方比例清单：{rel_m}")
                    else:
                        ltxt = _safe_read(mz, rel_m, MAX_XML_BYTES, budget, label=f"{label}:{mod}").decode("utf-8", errors="ignore")
                        if "clock_mode" not in ltxt or "#battery_level" not in ltxt:
                            errors.append(f"[{label}:{mod}] {rel_m} 缺少 clock_mode 或 #battery_level")
            elif fmt == "itz" and mod == "lockscreen":
                v_manifest = None
                outer_files = [n for n in mnames if not n.endswith("/")]
                if outer_files != ["lockscreen.itz"]:
                    errors.append(f"[{label}:{mod}] OriginOS 4 锁屏外层 ZIP 须仅含 lockscreen.itz，实际：{outer_files}")
                if "lockscreen.itz" in mnames:
                    ls_itz = _open_nested(mz, "lockscreen.itz", f"{label}:{mod}", errors, budget)
                    if ls_itz is not None:
                        with ls_itz:
                            itz_names = set(ls_itz.namelist())
                            for req_ls in (
                                "description.xml",
                                "lockscreen/1720772889149.zip",
                                "preview/preview_lockscreen_0.jpg",
                                "preview/preview_lockscreen_1.jpg",
                            ):
                                if req_ls not in itz_names:
                                    errors.append(f"[{label}:{mod}:lockscreen.itz] 缺少官方锁屏条目：{req_ls}")
                            if "description.xml" in itz_names:
                                dtxt = _safe_read(ls_itz, "description.xml", MAX_XML_BYTES, budget, label=f"{label}:{mod}:lockscreen.itz").decode("utf-8", errors="ignore")
                                if "<![CDATA[-12]]>" not in dtxt:
                                    errors.append(f"[{label}:{mod}:lockscreen.itz] description.xml 缺少引擎代号 <![CDATA[-12]]>")
                                if "<![CDATA[1720772889149]]>" not in dtxt:
                                    errors.append(f"[{label}:{mod}:lockscreen.itz] description.xml title 须为 <![CDATA[1720772889149]]>")
                            inner_zips = [n for n in ls_itz.namelist() if n.startswith("lockscreen/") and n.endswith(".zip")]
                            if inner_zips:
                                ls_inner = _open_nested(ls_itz, inner_zips[0], f"{label}:{mod}:lockscreen.itz", errors, budget)
                                if ls_inner is not None:
                                    with ls_inner:
                                        if "manifest.xml" in ls_inner.namelist():
                                            v_manifest = _safe_read(ls_inner, "manifest.xml", MAX_XML_BYTES, budget, label=f"{label}:{mod}:lockscreen.itz").decode("utf-8", errors="ignore")
                elif "advance/manifest.xml" in mnames:
                    v_manifest = _safe_read(mz, "advance/manifest.xml", MAX_XML_BYTES, budget, label=f"{label}:{mod}").decode("utf-8", errors="ignore")
                if v_manifest is None:
                    errors.append(f"[{label}:{mod}] Vivo 锁屏缺少 manifest.xml")
                else:
                    if "clock_mode" not in v_manifest or "#battery_level" not in v_manifest:
                        errors.append(f"[{label}:{mod}] Vivo 锁屏缺少 clock_mode 或 #battery_level")
                    if "正在充电" not in v_manifest or "min(max(#battery_level,0),100)*4.8" not in v_manifest:
                        errors.append(f"[{label}:{mod}] Vivo 锁屏缺少实时充电胶囊进度条")
                    for stale_hex in ("#FFD4A259", "#FFE8C280"):
                        if stale_hex in v_manifest:
                            errors.append(f"[{label}:{mod}] Vivo 锁屏残留硬编码旧色：{stale_hex}")
                    if "#screen_height" not in v_manifest:
                        errors.append(f"[{label}:{mod}] Vivo 锁屏底部控件须使用 #screen_height 锚定（适配折叠屏/平板）")
                    for fixed_y in ('y="1848"', 'y="2002"', 'y="2120"'):
                        if fixed_y in v_manifest:
                            errors.append(f"[{label}:{mod}] Vivo 锁屏禁止硬编码底部固定坐标 {fixed_y}（会导致折叠屏内屏越界）")
            if mod == "com.vivo.card":
                obf = [
                    n for n in mnames
                    if not n.endswith("/") and not n.startswith("bg_") and n.lower().endswith((".webp", ".png"))
                ]
                metrics["supercard_obf_count"] = len(obf)
            elif fmt == "itz" and mod == "vivo":
                if "theme_values.xml" in mnames:
                    vroot = _parse_xml(mz, "theme_values.xml", f"{label}:{mod}", errors, budget)
                    if vroot is not None:
                        v_keys = {el.get("name") for el in vroot.findall("color") if el.get("name")}
                        for req_oi in ("originui_dialog_background", "originui_button_fill_color_rom13_0"):
                            if req_oi not in v_keys:
                                errors.append(f"[{label}:{mod}] theme_values.xml 缺少 OriginUI 总闸门色键：{req_oi}")
            elif fmt == "itz" and mod == "com.android.bbksoundrecorder":
                if "theme_values.xml" in mnames:
                    rroot = _parse_xml(mz, "theme_values.xml", f"{label}:{mod}", errors, budget)
                    if rroot is not None:
                        r_keys = {el.get("name") for el in rroot.findall("color") if el.get("name")}
                        if "window_background" in r_keys:
                            errors.append(f"[{label}:{mod}] 禁止覆盖原生纯黑 window_background（请用 white_window_background_color）")
            elif fmt == "itz" and mod in ("com.android.contacts", "com.android.dialer"):
                if "theme_values.xml" in mnames:
                    droot = _parse_xml(mz, "theme_values.xml", f"{label}:{mod}", errors, budget)
                    if droot is not None:
                        d_cols = {el.get("name"): (el.text or "").strip().upper() for el in droot.findall("color") if el.get("name")}
                        bad_fab = "theme_fab_bg_color" if mod == "com.android.dialer" else "dialer_theme_fab_bg_color"
                        if bad_fab in d_cols and not d_cols[bad_fab].startswith("#00"):
                            errors.append(f"[{label}:{mod}] 禁止给 {bad_fab} 填不透明色（原生透明）：{d_cols[bad_fab]}")
            elif fmt == "itz" and mod == "com.android.mms":
                if "theme_values.xml" in mnames:
                    mroot = _parse_xml(mz, "theme_values.xml", f"{label}:{mod}", errors, budget)
                    if mroot is not None:
                        m_cols = {el.get("name"): (el.text or "").strip().upper() for el in mroot.findall("color") if el.get("name")}
                        if (
                            "mms_title_text_color" in m_cols
                            and m_cols["mms_title_text_color"] == m_cols.get("compose_send_text_color")
                            and m_cols["mms_title_text_color"] != m_cols.get("from_context_font_color")
                        ):
                            errors.append(f"[{label}:{mod}] mms_title_text_color 误用强调色（应为主文字色）：{m_cols['mms_title_text_color']}")
            elif fmt == "itz" and mod == "com.android.settings":
                if "theme_values.xml" in mnames:
                    sroot = _parse_xml(mz, "theme_values.xml", f"{label}:{mod}", errors, budget)
                    if sroot is not None:
                        s_keys = {el.get("name") for el in sroot.findall("color") if el.get("name")}
                        for req_os7 in ("origin_settings_bg_rom17", "preference_card_background_rom17_0"):
                            if req_os7 not in s_keys:
                                errors.append(f"[{label}:{mod}] theme_values.xml 缺少 OriginOS 7 设置配色键：{req_os7}")
            elif fmt == "itz" and mod == "com.android.filemanager":
                if "theme_values.xml" in mnames:
                    froot = _parse_xml(mz, "theme_values.xml", f"{label}:{mod}", errors, budget)
                    if froot is not None:
                        f_cols = {el.get("name"): (el.text or "").strip().upper() for el in froot.findall("color") if el.get("name")}
                        if f_cols.get("global_theme_color_black") and f_cols["global_theme_color_black"] != f_cols.get("text_color_primary"):
                            errors.append(f"[{label}:{mod}] global_theme_color_black 应与主文字色 text_color_primary 一致")
            elif mod == "com.android.systemui" and fmt == "itz":
                for fn in mnames:
                    if fn.startswith("vivo_qs_focus_mode_"):
                        errors.append(f"[{label}:{mod}] v9.0 禁止注入专注模式图标覆盖：{fn}")
                    elif fn.endswith(".png") and fn.startswith(("vivo_battery_", "vivo_save_mode_battery_")):
                        raw_bat = _safe_read(mz, fn, MAX_IMAGE_BYTES, budget, label=f"{label}:{mod}")
                        if len(raw_bat) >= 24 and raw_bat[:8] == b"\x89PNG\r\n\x1a\n":
                            bw, bh = struct.unpack(">II", raw_bat[16:24])
                            if bh != 30:
                                errors.append(f"[{label}:{mod}] 电池图标高度须严格 30px：{fn} ({bw}x{bh})")
                            elif fn.startswith(("vivo_battery_percent_in_20_", "vivo_battery_percent_in_charge_20_")):
                                if bw > 68:
                                    errors.append(f"[{label}:{mod}] 百分比电池过宽（>68px）：{fn} ({bw}x{bh})")
                            elif fn.startswith(("vivo_battery_engine_charge_20_", "vivo_battery_flash_charge_20_")):
                                if bw > 50:
                                    errors.append(f"[{label}:{mod}] 闪充/双擎电池过宽（>50px）：{fn} ({bw}x{bh})")
                            elif bw > 46:
                                errors.append(f"[{label}:{mod}] 常规/充电电池过宽（>46px）：{fn} ({bw}x{bh})")
            elif mod == "com.vivo.systemuiplugin":
                imgs = [n for n in mnames if not n.endswith("/") and n.lower().endswith((".png", ".webp"))]
                metrics["cc_plugin_entries"] = len(imgs)
                for fn in imgs:
                    raw = _safe_read(mz, fn, MAX_IMAGE_BYTES, budget, label=f"{label}:{mod}")
                    if not raw:
                        errors.append(f"[{label}:{mod}] 空图片资源：{fn}")
                    elif fn.startswith(FORBIDDEN_CC_PLUGIN_PREFIXES):
                        errors.append(f"[{label}:{mod}] 纯配色控制中心禁止注入开关/专注模式/音乐按钮覆盖图：{fn}")
                if "theme_values.xml" in mnames:
                    tv_root = _parse_xml(mz, "theme_values.xml", f"{label}:{mod}", errors, budget)
                    if tv_root is not None:
                        present_cols = {el.get("name") for el in tv_root.findall("color") if el.get("name")}
                        missing_bat = sorted(QS_BATTERY_COLOR_KEYS - present_cols)
                        if missing_bat:
                            errors.append(f"[{label}:{mod}] 缺少省电模式电池配色键：{missing_bat[:5]}")
            checked += 1
    if fmt == "mtz" and "boots/bootanimation.zip" in name_set:
        bz = _open_nested(outer, "boots/bootanimation.zip", label, errors, budget)
        if bz is not None:
            with bz:
                binfos = bz.infolist()
                bnames = [i.filename for i in binfos]
                if "desc.txt" not in bnames:
                    errors.append(f"[{label}:boots/bootanimation.zip] 缺少 desc.txt")
                compressed = [i.filename for i in binfos if i.compress_type != ZIP_STORED]
                if compressed:
                    errors.append(f"[{label}:boots/bootanimation.zip] 所有条目须为 ZIP_STORED（未压缩），发现压缩项：{compressed[:5]}")
                frame_dirs = {
                    n.split("/", 1)[0]
                    for n in bnames
                    if "/" in n and not n.endswith("/") and n.lower().endswith((".png", ".jpg", ".jpeg"))
                }
                if not frame_dirs:
                    errors.append(f"[{label}:boots/bootanimation.zip] 至少须包含 1 个带图片的帧目录")
                metrics["bootanimation_frames"] = sum(
                    1 for n in bnames
                    if "/" in n and not n.endswith("/") and n.lower().endswith((".png", ".jpg", ".jpeg"))
                )
    if fmt == "itz" and "lockscreen/manifest.xml" in name_set:
        _parse_xml(outer, "lockscreen/manifest.xml", label, errors, budget)
        checked += 1
    metrics["full_theme_modules"] = checked


def _audit_color(outer: ZipFile, names: list[str], label: str, device_color_editor: str | None,
                 errors: list[str], warnings: list[str], metrics: dict,
                 budget: _AuditBudget | None = None):
    root = _parse_xml(outer, "themeInfo.xml", label, errors, budget)
    if root is None:
        return
    if root.tag not in ("OplusSmartPhoneThemeInfo", "OppoSmartPhoneThemeInfo"):
        errors.append(f"[{label}] themeInfo.xml 根节点非法：{root.tag}")
    editor = (root.findtext("EditorVersion") or "").strip()
    if not EDITOR_VERSION_RE.fullmatch(editor):
        errors.append(f"[{label}] EditorVersion 格式异常：{editor or '(空)'}")
    elif device_color_editor and editor != device_color_editor:
        errors.append(f"[{label}] EditorVersion 与目标设备不一致（主题 {editor} != 设备 {device_color_editor}）")
    if not (root.findtext("UUID") or "").strip():
        errors.append(f"[{label}] themeInfo.xml 缺少 UUID")

    declared = {}
    pkg_info = root.find("packageInfo")
    if pkg_info is None:
        errors.append(f"[{label}] themeInfo.xml 缺少 <packageInfo>")
    else:
        for node in pkg_info.findall("package"):
            mod = node.get("name")
            if mod:
                declared[mod] = node.get("version") or "001"
    files = [n for n in names if not n.endswith("/")]
    present_bases = {
        _color_base_name(n)
        for n in files
        if n not in COLOR_SKIP_EXACT and not n.startswith(COLOR_SKIP_PREFIX)
    }
    undeclared = sorted(present_bases - set(declared))
    ghost = sorted(set(declared) - present_bases)
    if undeclared:
        errors.append(f"[{label}] 存在未在 <packageInfo> 声明的模块：{', '.join(undeclared)}")
    if ghost:
        errors.append(f"[{label}] <packageInfo> 声明了不存在的幽灵模块：{', '.join(ghost)}")
    name_set = set(names)
    for req in COLOR_REQUIRED:
        if req not in name_set:
            errors.append(f"[{label}] 缺少必备预览文件：{req}")

    wall = _open_nested(outer, "wallpaper", label, errors, budget)
    if wall is not None:
        with wall:
            wnames = set(wall.namelist())
            for req in (
                "res/drawable-xxhdpi/oppo_default_wallpaper.jpg",
                "res/drawable-xxhdpi/oppo_default_keyguard_wallpaper.jpg",
            ):
                if req not in wnames:
                    errors.append(f"[{label}:wallpaper] 缺少 {req}")

    icons = _open_nested(outer, "icons", label, errors, budget)
    if icons is not None:
        with icons:
            inames = set(icons.namelist())
            prefix = "res/drawable-xxhdpi/"
            pngs = {n for n in inames if n.startswith(prefix) and n.endswith(".png") and "/" not in n[len(prefix):]}
            metrics["unique_pngs"] = len(pngs)
            metrics["icons"] = len(pngs)
            if not pngs:
                errors.append(f"[{label}:icons] 未找到 {prefix}*.png 图标")
            idx = _parse_xml(icons, "allApps.xml", f"{label}:icons", errors, budget)
            if idx is not None:
                if idx.tag != "iconinfo":
                    errors.append(f"[{label}:icons] allApps.xml 根节点非法：{idx.tag}")
                metrics["icons"] = len(idx)
                referenced = {prefix + (el.attrib.get("name") or "") for el in idx}
                missing = sorted(referenced - pngs)
                if missing:
                    errors.append(f"[{label}:icons] allApps.xml 引用了不存在的 PNG（前 5 项）：{', '.join(missing[:5])}")
                orphans = sorted(pngs - referenced)
                if orphans:
                    warnings.append(f"[{label}:icons] 存在 {len(orphans)} 个未被 allApps.xml 引用的孤立 PNG（前 5 项）：{', '.join(orphans[:5])}")
                pkgs_lower = {el.attrib["package"].lower() for el in idx if el.attrib.get("package")}
                _check_vendor_aliases(pkgs_lower, COLOROS_ALIASES, "ColorOS", f"{label}:icons", warnings)
            metrics["dynamic_icons"] = _audit_fancy_icons(icons, f"{label}:icons", errors, budget=budget)
            if any(n.startswith("fancy_icons/ic_launcher_calendar/") and not n.endswith("/") for n in inames):
                errors.append(f"[{label}:icons] ColorOS 动态日历不应输出无效冗余目录 fancy_icons/ic_launcher_calendar/")
            if any(n.startswith("fancy_icons/ic_launcher_calender/") and not n.endswith("/") for n in inames):
                cal_manifest = "fancy_icons/ic_launcher_calender/manifest.xml"
                if cal_manifest in inames:
                    cal_xml = _safe_read(icons, cal_manifest, MAX_XML_BYTES, budget, label=f"{label}:icons").decode("utf-8", errors="ignore")
                    for token in ('width="190"', 'height="190"', 'screenWidth="1080"', 'DateTime.Hour'):
                        if token not in cal_xml:
                            errors.append(f"[{label}:icons] ColorOS 动态日历 manifest.xml 缺少 {token}")
                    if "VariableBinders" in cal_xml or "BroadcastBinder" in cal_xml:
                        errors.append(f"[{label}:icons] ColorOS 动态日历 manifest.xml 不应包含 VariableBinders/BroadcastBinder")
                cal_img_prefix = "fancy_icons/ic_launcher_calender/images/drawable-xxhdpi/"
                cal_imgs = [n for n in inames if n.startswith(cal_img_prefix) and n.endswith(".png")]
                if not cal_imgs:
                    errors.append(f"[{label}:icons] ColorOS 动态日历图片须位于 {cal_img_prefix}")
                else:
                    for cp in (cal_imgs[0], cal_imgs[-1]):
                        sz = _png_size(_safe_read(icons, cp, MAX_IMAGE_BYTES, budget, label=f"{label}:icons"))
                        if sz != (190, 190):
                            errors.append(f"[{label}:icons] ColorOS 动态日历尺寸须为 190×190：{cp} -> {sz}")
            if any(n.startswith("fancy_icons/ic_launcher_clock/") and not n.endswith("/") for n in inames):
                ck_manifest = "fancy_icons/ic_launcher_clock/manifest.xml"
                if ck_manifest in inames:
                    c_xml = _safe_read(icons, ck_manifest, MAX_XML_BYTES, budget, label=f"{label}:icons").decode("utf-8", errors="ignore")
                    for token in ('angle=', 'centerX=', 'centerY=', 'frameRate="0"', 'DateTime.Minute'):
                        if token not in c_xml:
                            errors.append(f"[{label}:icons] ColorOS 动态时钟 manifest.xml 缺少 {token}")
                for ck in ("clock_day_bg.png", "clock_day_hour.png", "clock_day_minute.png"):
                    ck_path = f"fancy_icons/ic_launcher_clock/images/drawable-xxhdpi/{ck}"
                    if ck_path not in inames:
                        errors.append(f"[{label}:icons] ColorOS 动态时钟缺少官方路径文件：{ck_path}")
                    else:
                        sz = _png_size(_safe_read(icons, ck_path, MAX_IMAGE_BYTES, budget, label=f"{label}:icons"))
                        if sz != (190, 190):
                            errors.append(f"[{label}:icons] ColorOS 动态时钟尺寸须为 190×190：{ck_path} -> {sz}")


def _check_alpha_half(
    zf: ZipFile,
    path: str,
    budget: _AuditBudget | None = None,
    label: str = "",
) -> tuple[int, int]:
    raw = _safe_read(zf, path, MAX_IMAGE_BYTES, budget, label=label)
    with _open_image_checked(raw) as im:
        rgba = im.convert("RGBA")
        a_band = rgba.split()[3]
        w_h, h_h = rgba.size
        top_a = sum(1 for y in range(h_h // 2) for x in range(w_h) if a_band.getpixel((x, y)) > 32)
        bot_a = sum(1 for y in range(h_h // 2, h_h) for x in range(w_h) if a_band.getpixel((x, y)) > 32)
        return top_a, bot_a


def _audit_vivo_dynamic_groups(zf: ZipFile, base_prefix: str, dyn_groups: list[str], name_set: set[str],
                               expected_sz: tuple[int, int] | None, label: str, errors: list[str],
                               budget: _AuditBudget | None = None):
    vivo_weather_states = (
        "dynamic_weather_sun.png",
        "dynamic_weather_cloudy.png",
        "dynamic_weather_overcast.png",
        "dynamic_weather_fog.png",
        "dynamic_weather_haze.png",
        "dynamic_weather_rain.png",
        "dynamic_weather_thunder.png",
        "dynamic_weather_snow.png",
    )
    vivo_weather_required = (
        *vivo_weather_states,
        "dynamic_weather_bg.png",
        "dynamic_weather_degree.png",
        "dynamic_weather_minus.png",
        *(fn.replace(".png", "_1x1.png") for fn in vivo_weather_states),
        *("dark/" + fn.replace(".png", "_1x1.png") for fn in vivo_weather_states),
    )
    vivo_clock_required = (
        "clock_dial.png",
        "clock_dial_update.png",
        "clock_dial_0.png",
        "clock_dial_1.png",
        "clock_hour.png",
        "clock_minute.png",
        "clock_dial_center.png",
        "clock_dial_2x2_0.png",
        "clock_dial_2x2_1.png",
        "clock_hour_2x2.png",
        "clock_minute_2x2.png",
        "clock_dial_center_2x2.png",
        "dark/clock_dial_2x2_0.png",
        "dark/clock_dial_2x2_1.png",
        "dark/clock_hour_2x2.png",
        "dark/clock_minute_2x2.png",
        "dark/clock_dial_center_2x2.png",
    )
    vivo_cal_bg_required = (
        "calendar_bg.png",
        "calendar_bg_update.png",
        "calendar_bg_0.png",
        "calendar_bg_1.png",
        "calendar_bg_1x1_0.png",
        "calendar_bg_1x1_1.png",
        "dark/calendar_bg_1x1_0.png",
        "dark/calendar_bg_1x1_1.png",
    )
    for grp in dyn_groups:
        grp_prefix = f"{base_prefix}{grp}/"
        manifest_path = f"{grp_prefix}manifest.xml"
        if manifest_path not in name_set:
            errors.append(f"[{label}] vivo 动态图标目录缺少 manifest.xml：{grp_prefix}")
            continue
        raw_manifest = _safe_read(zf, manifest_path, MAX_XML_BYTES, budget, label=label)
        c_root = _parse_xml_bytes(raw_manifest, manifest_path, label, errors)
        if grp == "com.android.BBKClock":
            c_xml = raw_manifest.decode("utf-8", errors="ignore")
            if "<enableClock>true</enableClock>" not in c_xml and "<enableClock>false</enableClock>" not in c_xml:
                errors.append(f"[{label}] com.android.BBKClock/manifest.xml 须包含 <enableClock>true|false</enableClock>")
            missing_clk = [fn for fn in vivo_clock_required if f"{grp_prefix}{fn}" not in name_set]
            if missing_clk:
                errors.append(f"[{label}] com.android.BBKClock 缺少 OS4/OS7 动态时钟素材：{', '.join(missing_clk[:6])}")
            if c_root is not None:
                max_off = expected_sz[0] if expected_sz else 320
                for tag in ("hourleftoffset", "minleftoffset", "centerleftoffset"):
                    txt = (c_root.findtext(tag) or "").strip()
                    if txt:
                        try:
                            ov = int(txt)
                            if ov >= 0 or abs(ov) > max_off:
                                errors.append(f"[{label}] com.android.BBKClock {tag}={ov} 越界（须在 -{max_off}..-1）")
                        except ValueError:
                            errors.append(f"[{label}] com.android.BBKClock {tag} 非整数：{txt}")
            if Image is not None:
                for hp in ("clock_hour.png", "clock_hour_2x2.png"):
                    full_hp = f"{grp_prefix}{hp}"
                    if full_hp in name_set:
                        top_a, bot_a = _check_alpha_half(zf, full_hp, budget, label)
                        if top_a + bot_a > 0 and top_a > bot_a * 2:
                            errors.append(f"[{label}] com.android.BBKClock {hp} 未旋转至 6 点钟方向（top={top_a}, bot={bot_a}）")
                min_2x2 = f"{grp_prefix}clock_minute_2x2.png"
                if min_2x2 in name_set:
                    top_a, bot_a = _check_alpha_half(zf, min_2x2, budget, label)
                    if top_a + bot_a > 0 and bot_a > top_a * 2:
                        errors.append(f"[{label}] com.android.BBKClock clock_minute_2x2.png 须朝上 12 点钟方向（top={top_a}, bot={bot_a}）")
        elif grp == "com.bbk.calendar":
            cal_xml = raw_manifest.decode("utf-8", errors="ignore")
            if "<calendardate>true</calendardate>" not in cal_xml:
                errors.append(f"[{label}] com.bbk.calendar/manifest.xml 须包含 <calendardate>true</calendardate>（避免 OS7 隐藏日期数字）")
            if "<dateimage>false</dateimage>" in cal_xml or f"{grp_prefix}calendar_bg.png" in name_set:
                missing_cal = [fn for fn in vivo_cal_bg_required if f"{grp_prefix}{fn}" not in name_set]
                if missing_cal:
                    errors.append(f"[{label}] com.bbk.calendar 缺少 OS4/OS7 动态日历背景素材：{', '.join(missing_cal[:6])}")
        elif grp == "com.vivo.weather":
            w_xml = raw_manifest.decode("utf-8", errors="ignore")
            if "<weatherEnabled>true</weatherEnabled>" not in w_xml and "<weatherEnabled>false</weatherEnabled>" not in w_xml:
                errors.append(f"[{label}] com.vivo.weather/manifest.xml 须包含 <weatherEnabled>true|false</weatherEnabled>")
            if "<version>3</version>" not in w_xml:
                errors.append(f"[{label}] com.vivo.weather/manifest.xml 缺少 <version>3</version>")
            if "<enableWeather>" in w_xml:
                errors.append(f"[{label}] com.vivo.weather/manifest.xml 含已废弃标签 <enableWeather>")
            missing_w = [fn for fn in vivo_weather_required if f"{grp_prefix}{fn}" not in name_set]
            if missing_w:
                errors.append(f"[{label}] com.vivo.weather 缺少 OS4/OS7 动态天气素材：{', '.join(missing_w[:6])}")


def _audit_itz(outer: ZipFile, names: list[str], label: str, errors: list[str], warnings: list[str], metrics: dict,
               budget: _AuditBudget | None = None):
    root = _parse_xml(outer, "description.xml", label, errors, budget)
    if root is not None:
        if root.tag != "theme":
            errors.append(f"[{label}] description.xml 根节点必须为 <theme>，实际为 <{root.tag}>")
        id_val = (root.findtext("id") or "").strip()
        if not DIGITS_9_RE.fullmatch(id_val) or id_val != (root.findtext("id3") or "").strip() or id_val != (root.findtext("uid") or "").strip():
            errors.append(f"[{label}] description.xml 的 id/id3/uid 必须为一致的 9 位数字")
        if root.find("titles") is None:
            errors.append(f"[{label}] description.xml 缺少 <titles>")
        if not (root.findtext("edition") or "").strip():
            errors.append(f"[{label}] description.xml 缺少 <edition>")
    font_files = [n for n in names if n.startswith("fonts/") and not n.endswith("/")]
    if font_files:
        errors.append(f"[{label}] OriginOS 主题禁止携带 fonts/ 目录（共 {len(font_files)} 项）")
    for n in names:
        if n.lower().endswith(".9.png") and b"npTc" in _safe_read(outer, n, MAX_IMAGE_BYTES, budget, label=label):
            errors.append(f"[{label}] 检测到二进制 npTc 块 .9.png：{n}")
    name_set = set(names)
    for req in ITZ_REQUIRED:
        if req not in name_set:
            errors.append(f"[{label}] 缺少必备文件：{req}")
    first_icon_idx = next((i for i, n in enumerate(names) if n.startswith("icons/") and not n.endswith("/")), None)
    first_sys_idx = next((i for i, n in enumerate(names) if n in ("lockscreen", "vivo", "com.android.systemui")), None)
    if first_icon_idx is not None and first_sys_idx is not None and first_icon_idx > first_sys_idx:
        errors.append(f"[{label}] BBKTheme 顺序嗅探违规：icons/（idx={first_icon_idx}）须早于系统/锁屏模块（idx={first_sys_idx}）")
    for cf_path, exp_sz in VIVO_CLONE_FLAG_EXPECTED:
        if cf_path not in name_set:
            errors.append(f"[{label}] 缺少 OriginOS 4–7 防回退分身角标：{cf_path}")
        else:
            raw_cf = _safe_read(outer, cf_path, MAX_IMAGE_BYTES, budget, label=label)
            if b"npTc" in raw_cf:
                errors.append(f"[{label}] 分身角标禁止包含 npTc：{cf_path}")
            sz = _png_size(raw_cf)
            if sz != exp_sz:
                errors.append(f"[{label}] 分身角标尺寸须为 {exp_sz}：{cf_path} -> {sz}")
    if "launcher/iconsize.xml" in name_set:
        _parse_xml(outer, "launcher/iconsize.xml", label, errors, budget)
    if "launcher/xxxhdpi/iconsize.xml" in name_set:
        _parse_xml(outer, "launcher/xxxhdpi/iconsize.xml", label, errors, budget)
    pngs = [n for n in names if n.startswith("icons/") and n.endswith(".png") and "/" not in n[len("icons/"):]]
    metrics["icons"] = len(pngs)
    if not pngs:
        errors.append(f"[{label}] icons/ 下未找到任何 .png 图标")
    elif len(pngs) > 2000:
        errors.append(f"[{label}] 静态图标数量超过 vivo 2000 上限：{len(pngs)}")
    elif len(pngs) < 2000:
        _check_vendor_aliases(_png_stems_lower(pngs), VIVO_ALIASES, "vivo", label, warnings)
    dyn_dirs = [n for n in names if n.startswith("icons/dynamic_icon/") and n.endswith("/")]
    dyn_files = [n for n in names if n.startswith("icons/dynamic_icon/") and not n.endswith("/")]
    for d in dyn_dirs:
        if not any(f.startswith(d) for f in dyn_files):
            errors.append(f"[{label}] 禁止包含空的动态图标目录：{d}")
    dyn_groups = sorted({n.split("/")[2] for n in dyn_files if len(n.split("/")) >= 4})
    metrics["dynamic_icons"] = len(dyn_groups)
    vivo_weather_small_pngs = {
        "icons/dynamic_icon/com.vivo.weather/dynamic_weather_degree.png",
        "icons/dynamic_icon/com.vivo.weather/dynamic_weather_minus.png",
    }
    expected_sz = _png_size(_safe_read(outer, pngs[0], MAX_IMAGE_BYTES, budget, label=label)) if pngs else None
    _audit_vivo_dynamic_groups(outer, "icons/dynamic_icon/", dyn_groups, name_set, expected_sz, label, errors, budget)
    if dyn_files and pngs:
        for f in dyn_files:
            if not f.endswith(".png"):
                continue
            raw = _safe_read(outer, f, MAX_IMAGE_BYTES, budget, label=label)
            if f in vivo_weather_small_pngs:
                if not raw or not raw.startswith(b"\x89PNG\r\n\x1a\n"):
                    errors.append(f"[{label}] vivo 动态天气符号图须为非空有效 PNG：{f}")
                    continue
                sz = _png_size(raw)
                if sz is None or not (8 <= sz[0] <= 64 and 8 <= sz[1] <= 64):
                    errors.append(f"[{label}] vivo 动态天气符号图尺寸异常（须在 8..64 px）：{f} -> {sz}")
            elif expected_sz is not None:
                sz = _png_size(raw)
                if sz != expected_sz:
                    errors.append(f"[{label}] vivo 动态图标尺寸 {sz} 与静态图标 {expected_sz} 不一致：{f}")


def _png_stems_lower(png_names: list[str]) -> set[str]:
    return {Path(n).name[:-4].lower() for n in png_names if n.endswith(".png")}


def _check_vendor_aliases(
    stems_lower: set[str],
    pairs: tuple[tuple[str, str], ...],
    vendor_label: str,
    label: str,
    warnings: list[str],
):
    missing = [
        f"{src} -> {alias}"
        for src, alias in pairs
        if src.lower() in stems_lower and alias.lower() not in stems_lower
    ]
    if missing:
        warnings.append(f"[{label}] 缺少 {len(missing)} 组 {vendor_label} 历史系统别名：{'; '.join(missing[:5])}")


def _check_hyperos_aliases(png_names: list[str], label: str, warnings: list[str]):
    _check_vendor_aliases(_png_stems_lower(png_names), HYPEROS_ALIASES, "HyperOS", label, warnings)


def _audit_transform_config(tc: ET.Element, label: str, errors: list[str], *, check_hyperos_clean: bool = False, ui_num: int = 15):
    if tc.tag != "IconTransform":
        errors.append(f"[{label}:icons] transform_config.xml 根节点异常：{tc.tag}")
        return
    mask_val = next(
        ((c.get("value") or "").strip() for c in tc.findall("Config") if c.get("name") == "ConfigIconMask"),
        "",
    )
    if not mask_val:
        errors.append(f"[{label}:icons] transform_config.xml 缺少非空 ConfigIconMask")
    if check_hyperos_clean and ui_num >= 15:
        if (tc.find("PointsMapping") is not None
                or tc.find("OverridedIrregularContentWidth") is not None
                or tc.find("OverridedIrregularContentHeight") is not None):
            errors.append(
                f"[{label}:icons] 澎湃 OS (uiVersion={ui_num}) 的 transform_config.xml 禁止包含老版 MIUI "
                "PointsMapping / OverridedIrregularContent* 标签（易致设置→桌面闪退）"
            )


def _audit_mtz(outer: ZipFile, names: list[str], label: str, errors: list[str], warnings: list[str], metrics: dict,
               budget: _AuditBudget | None = None):
    ui_num = 15
    ui_parsed = False
    root = _parse_xml(outer, "description.xml", label, errors, budget)
    if root is not None:
        if root.tag != "theme":
            errors.append(f"[{label}] description.xml 根节点必须为 <theme>，实际为 <{root.tag}>")
        ui_text = (root.findtext("uiVersion") or "").strip()
        if not ui_text:
            errors.append(f"[{label}] description.xml 缺少 <uiVersion>")
        else:
            try:
                ui_num = int(ui_text)
                ui_parsed = True
            except ValueError:
                errors.append(f"[{label}] description.xml <uiVersion> 非法（须为整数）：{ui_text}")
                ui_num = 15
        adapter_ver = (root.findtext("miuiAdapterVersion") or "").strip()
        if not adapter_ver:
            errors.append(f"[{label}] description.xml 缺少 <miuiAdapterVersion>")
        elif adapter_ver not in ("2.0", "3.0", "3.1", "3.2", "3.3"):
            errors.append(f"[{label}] miuiAdapterVersion 非官方标准值（须为 2.0/3.0/3.1/3.2/3.3）：{adapter_ver}")
        elif ui_parsed:
            expected_adapters = _expected_miui_adapters(ui_num)
            if adapter_ver not in expected_adapters:
                errors.append(
                    f"[{label}] uiVersion={ui_num} 与 miuiAdapterVersion={adapter_ver} 错配"
                    f"（应为 {'/'.join(expected_adapters)}）"
                )
        res_type = (root.findtext("resourceType") or "").strip()
        if res_type != "theme":
            errors.append(f"[{label}] description.xml 缺少 <resourceType>theme</resourceType>（实际：{res_type or '<空>'}）")
    if metrics.get("bytes", 0) > MTZ_DESIGNER_STATION_WARN_BYTES:
        warnings.append(
            f"[{label}] MTZ 包体 {metrics['bytes'] / MIB:.1f} MiB 超过小米主题设计师站 80 MiB 上传上限"
            "（本地自用导入不受影响，上传设计师站建议精简图标）"
        )
    name_set = set(names)
    for req in MTZ_REQUIRED:
        if req not in name_set:
            errors.append(f"[{label}] 缺少必备条目：{req}")
    if "com.miui.home" in name_set:
        home = _open_nested(outer, "com.miui.home", label, errors, budget)
        if home is not None:
            home.close()
    icons = _open_nested(outer, "icons", label, errors, budget)
    if icons is not None:
        with icons:
            inames = icons.namelist()
            tc = _parse_xml(icons, "transform_config.xml", f"{label}:icons", errors, budget)
            if tc is not None:
                _audit_transform_config(tc, label, errors, check_hyperos_clean=True, ui_num=ui_num)
            prefix = "res/drawable-xxhdpi/"
            pngs = [n for n in inames if n.startswith(prefix) and n.endswith(".png") and "/" not in n[len(prefix):]]
            metrics["icons"] = len(pngs)
            if not pngs:
                errors.append(f"[{label}:icons] 未找到 {prefix}*.png 图标")
            else:
                _check_hyperos_aliases(pngs, f"{label}:icons", warnings)
                for sample in (pngs[0], pngs[-1]):
                    sz = _png_size(_safe_read(icons, sample, MAX_IMAGE_BYTES, budget, label=f"{label}:icons"))
                    if sz is not None and (sz[0] > 224 or sz[1] > 224):
                        errors.append(f"[{label}:icons] MTZ 静态图标超出官方上限 224×224：{sample} -> {sz}")
            _audit_miui_dynamic_flag(icons, tc, f"{label}:icons", errors, metrics, is_miui=True, budget=budget)
            if (any(n.startswith("fancy_icons/com.android.calendar/") and not n.endswith("/") for n in inames)
                    and "fancy_icons/com.xiaomi.calendar/manifest.xml" not in inames):
                errors.append(f"[{label}:icons] MTZ 含动态日历但缺少 fancy_icons/com.xiaomi.calendar/")


def _audit_hwt_hnt(outer: ZipFile, names: list[str], fmt: str, path: Path, label: str,
                   errors: list[str], warnings: list[str], metrics: dict,
                   budget: _AuditBudget | None = None):
    if not ASCII_STEM_RE.fullmatch(path.stem):
        warnings.append(f"[{label}] 文件名含非 ASCII 或连字符，华为/荣耀商店可能反复当成新主题：{path.name}")
    if len(names) > 20000:
        errors.append(f"[{label}] 顶层条目数超过 20000：{len(names)}")
    root = _parse_xml(outer, "description.xml", label, errors, budget)
    if root is not None:
        expected_root = "HwTheme" if fmt == "hwt" else "HnTheme"
        if root.tag != expected_root:
            errors.append(f"[{label}] description.xml 根节点必须为 <{expected_root}>，实际为 <{root.tag}>")
        if fmt == "hnt":
            if root.find("screen") is not None:
                errors.append(f"[{label}] 荣耀 HNT description.xml 不应包含 <screen> 标签（防折叠屏适配异常）")
            extra_raw = root.findtext("extra") or ""
            is_hnt_full = "framework-res-hnext" in names or "com.android.systemui" in names
            expected_flag = "1" if is_hnt_full else "0"
            try:
                extra = json.loads(extra_raw)
                if not isinstance(extra, dict) or "extraContentFlag" not in extra:
                    errors.append(f"[{label}] HNT extra JSON 缺少 extraContentFlag")
                elif str(extra.get("extraContentFlag")) != expected_flag:
                    errors.append(
                        f"[{label}] HNT extraContentFlag 应为 \"{expected_flag}\""
                        f"（{'大主题' if is_hnt_full else '仅图标'}），实际：{extra.get('extraContentFlag')}"
                    )
            except ValueError as exc:
                errors.append(f"[{label}] HNT extra 不是合法 JSON：{exc}")
    name_set = set(names)
    if root is not None and fmt == "hwt":
        if (root.findtext("screen") or "").strip() != "FHD":
            errors.append(f"[{label}] 华为 HWT description.xml 缺少 <screen>FHD</screen>")
        if root.find("briefInfo") is not None:
            errors.append(f"[{label}] 华为 HWT description.xml 禁止重复大写 <briefInfo>（仅保留小写 <briefinfo>）")
        if "com.android.systemui" not in name_set and (root.findtext("formatType") or "").strip() != "2":
            errors.append(f"[{label}] 纯图标 HWT description.xml 须声明 <formatType>2</formatType>")
    if "preview/" not in name_set:
        errors.append(f"[{label}] 缺少显式 preview/ 目录项")
    req_list = HWT_HNT_REQUIRED + (HWT_TABLET_REQUIRED if fmt == "hwt" else HNT_LAND_REQUIRED)
    for req in req_list:
        if req not in name_set:
            errors.append(f"[{label}] 缺少必备文件：{req}")
    if fmt == "hwt" and any(n.startswith("preview/preview_land_") for n in name_set):
        errors.append(f"[{label}] 华为 HWT 12.0 横屏预览须位于 preview-tablet/，而非 preview/preview_land_*")
    _check_image_size(outer, "wallpaper/home_wallpaper_0.jpg", (2160, 2160), label, warnings, budget)
    if "unlock/theme.xml" in name_set:
        uroot = _parse_xml(outer, "unlock/theme.xml", label, errors, budget)
        expected_uroot = "HnTheme" if fmt == "hnt" else "HWTheme"
        if uroot is not None and uroot.tag != expected_uroot:
            errors.append(f"[{label}] unlock/theme.xml 根节点必须为 <{expected_uroot}>，实际为 <{uroot.tag}>")
    if fmt == "hnt" and any(n.startswith("icons/icon_masks/") for n in name_set):
        errors.append(f"[{label}] 荣耀 HNT 禁止携带 icons/icon_masks/ 防止裁切自由造型图标")
    icons = _open_nested(outer, "icons", label, errors, budget)
    if icons is not None:
        with icons:
            inames = icons.namelist()
            if fmt == "hnt" and any(n.startswith("icon_masks/") for n in inames):
                errors.append(f"[{label}:icons] 荣耀 HNT 禁止携带 icon_masks/ 防止裁切自由造型图标")
            if len(inames) > 20000:
                errors.append(f"[{label}:icons] icons 模块条目超过 20000：{len(inames)}")
            pngs = [
                n for n in inames if n.endswith(".png") and "/" not in n
                and not (fmt == "hwt" and n == "icon_stack_largefolder_background.png")
            ]
            metrics["icons"] = len(pngs)
            if not pngs:
                errors.append(f"[{label}:icons] icons 模块未找到顶层 .png 图标")
            else:
                alias_pairs, alias_label = (HONOR_ALIASES, "荣耀") if fmt == "hnt" else (HUAWEI_ALIASES, "华为")
                _check_vendor_aliases(_png_stems_lower(pngs), alias_pairs, alias_label, f"{label}:icons", warnings)
            _audit_hw_dynamic_icons(outer, icons, fmt, label, errors, warnings, metrics, budget)


def _audit_magisk(outer: ZipFile, names: list[str], label: str, errors: list[str], warnings: list[str], metrics: dict,
                  budget: _AuditBudget | None = None):
    name_set = set(names)
    for req in MAGISK_REQUIRED:
        if req not in name_set:
            errors.append(f"[{label}] 缺少必备条目：{req}")
    if "module.prop" in name_set:
        prop = dict(
            line.split("=", 1)
            for line in _safe_read(outer, "module.prop", MAX_SCRIPT_BYTES, budget, label=label).decode("utf-8", errors="replace").splitlines()
            if "=" in line
        )
        mod_id = prop.get("id", "")
        if not re.fullmatch(r"[a-z0-9_]+", mod_id):
            errors.append(f"[{label}] module.prop id 格式非法：{mod_id}")
        elif re.search(r"\d", mod_id):
            errors.append(f"[{label}] module.prop id 不应包含数字：{mod_id}")
        for key in ("name", "version", "versionCode", "author"):
            if not prop.get(key):
                errors.append(f"[{label}] module.prop 缺少字段：{key}")
    for script in ("META-INF/com/google/android/update-binary", "customize.sh", "post-fs-data.sh", "service.sh", "uninstall.sh"):
        if script not in name_set:
            continue
        raw = _safe_read(outer, script, MAX_SCRIPT_BYTES, budget, label=label)
        if raw.startswith(b"\xef\xbb\xbf"):
            errors.append(f"[{label}] 脚本含 UTF-8 BOM：{script}")
        if b"\r" in raw:
            errors.append(f"[{label}] 脚本含 CRLF 换行：{script}")
        if b"chattr" in raw:
            errors.append(f"[{label}] 脚本禁止包含 chattr：{script}")
        if script == "post-fs-data.sh":
            if b"/data/user/0" in raw:
                errors.append(f"[{label}] post-fs-data.sh 禁止访问未解密的 /data/user/0")
            if b".skip_seed" not in raw:
                errors.append(f"[{label}] post-fs-data.sh 缺少 .skip_seed 动态图标保护逻辑")
            if b"fix_secontext" not in raw:
                errors.append(f"[{label}] post-fs-data.sh 缺少 fix_secontext（SELinux 上下文修复）")
        elif script == "customize.sh":
            if b"ro.mi.os.version.code" not in raw:
                errors.append(f"[{label}] customize.sh 缺少 ro.mi.os.version.code 澎湃版本探测")
            if b"ro.vivo.os.version" not in raw:
                errors.append(f"[{label}] customize.sh 缺少 ro.vivo.os.version OriginOS 版本探测")
            if b".skip_seed" not in raw:
                errors.append(f"[{label}] customize.sh 缺少 .skip_seed 写入逻辑")
        elif script == "service.sh":
            if b".cache_cleared" not in raw or b"com.xiaomi.market" not in raw:
                errors.append(f"[{label}] service.sh 缺少云图标与首次桌面缓存清理逻辑")
    icons = _open_nested(outer, "icons", label, errors, budget)
    if icons is not None:
        with icons:
            inames = icons.namelist()
            prefix = "res/drawable-xxhdpi/"
            pngs = [n for n in inames if n.startswith(prefix) and n.endswith(".png") and "/" not in n[len(prefix):]]
            metrics["icons"] = len(pngs)
            size = _png_size(_safe_read(icons, pngs[0], MAX_IMAGE_BYTES, budget, label=f"{label}:icons")) if pngs else None
            if size in ((240, 240), (320, 320)):
                if "transform_config.xml" in inames:
                    errors.append(f"[{label}:icons] OriginOS Magisk 模块不应包含 transform_config.xml")
                tc = None
            else:
                tc = _parse_xml(icons, "transform_config.xml", f"{label}:icons", errors, budget)
                if tc is not None:
                    _audit_transform_config(tc, label, errors, check_hyperos_clean=True)
            if not pngs:
                errors.append(f"[{label}:icons] 未找到 {prefix}*.png 图标")
            else:
                if size in ((240, 240), (320, 320)):
                    _check_vendor_aliases(_png_stems_lower(pngs), VIVO_ALIASES, "vivo", f"{label}:icons", warnings)
                else:
                    _check_hyperos_aliases(pngs, f"{label}:icons", warnings)
                    if size is not None and (size[0] > 224 or size[1] > 224):
                        errors.append(f"[{label}:icons] Magisk 小米静态图标超出官方上限 224×224：{pngs[0]} -> {size}")
            if size in ((240, 240), (320, 320)):
                vdyn_files = [n for n in inames if n.startswith("dynamic_icon/") and not n.endswith("/")]
                vdyn_groups = sorted({n.split("/")[1] for n in vdyn_files if len(n.split("/")) >= 3})
                metrics["dynamic_icons"] = len(vdyn_groups)
                _audit_vivo_dynamic_groups(icons, "dynamic_icon/", vdyn_groups, set(inames), size, f"{label}:icons", errors, budget)
            else:
                _audit_miui_dynamic_flag(icons, tc, f"{label}:icons", errors, metrics, is_miui=True, budget=budget)


def audit_theme(path: Path, fmt: str | None = None, device_color_editor: str | None = None) -> dict:
    """体检单个主题包并返回结构化报告字典。"""
    target = Path(path)
    errors: list[str] = []
    warnings: list[str] = []
    metrics: dict = {"bytes": 0, "entries": 0, "icons": 0, "dynamic_icons": 0, "full_theme_modules": 0, "binary_nptc": 0, "sw360dp_nptc": 0, "supercard_obf_count": 0, "cc_plugin_entries": 0}
    if not target.is_file():
        return {"file": str(target), "format": fmt or "unknown", "ok": False, "metrics": metrics,
                "errors": [f"找不到文件：{target}"], "warnings": warnings}

    metrics["bytes"] = target.stat().st_size
    detected = "unknown"
    try:
        detected = detect_format(target, fmt)
    except Exception as exc:
        return {"file": str(target), "format": detected, "ok": False, "metrics": metrics,
                "errors": [str(exc)], "warnings": warnings}

    cap = FORMAT_MAX_BYTES[detected]
    if cap is not None and metrics["bytes"] > cap:
        errors.append(f"[{target.name}] 文件体积超出上限：{metrics['bytes']} > {cap}")
        return {
            "file": str(target),
            "format": detected,
            "ok": False,
            "metrics": metrics,
            "errors": errors,
            "warnings": warnings,
        }

    budget = _AuditBudget()
    try:
        with ZipFile(target) as outer:
            names = _check_zip_container(outer, target.name, errors, budget)
            metrics["entries"] = len(names)
            if detected == "theme":
                _audit_color(outer, names, target.name, device_color_editor, errors, warnings, metrics, budget)
            elif detected == "itz":
                _audit_itz(outer, names, target.name, errors, warnings, metrics, budget)
            elif detected == "mtz":
                _audit_mtz(outer, names, target.name, errors, warnings, metrics, budget)
            elif detected in ("hwt", "hnt"):
                _audit_hwt_hnt(outer, names, detected, target, target.name, errors, warnings, metrics, budget)
            elif detected == "magisk":
                _audit_magisk(outer, names, target.name, errors, warnings, metrics, budget)
            if detected in ("theme", "itz", "mtz", "hwt", "hnt"):
                _audit_full_theme_modules(outer, names, detected, target.name, errors, metrics, budget)
    except _BudgetExceededError as exc:
        errors.append(str(exc))
    except BadZipFile as exc:
        errors.append(f"[{target.name}] 不是有效的 ZIP 文件：{exc}")

    return {
        "file": str(target),
        "format": detected,
        "ok": not errors,
        "metrics": metrics,
        "errors": errors,
        "warnings": warnings,
    }


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="跨厂商主题包独立体检工具")
    parser.add_argument("files", nargs="+", type=Path, help="待检查的主题文件")
    parser.add_argument("--format", dest="fmt", choices=sorted(FORMAT_MAX_BYTES), help="显式指定主题格式")
    parser.add_argument("--color-editor", help="目标 ColorOS 设备的 ro.oplus.theme.version（用于比对 EditorVersion）")
    parser.add_argument("--strict", action="store_true", help="将 warning 也视为失败退出码")
    parser.add_argument("--json", action="store_true", help="输出 JSON 格式报告")
    args = parser.parse_args(argv)

    reports = [audit_theme(p, args.fmt, args.color_editor) for p in args.files]
    failed = any((not r["ok"]) or (args.strict and r["warnings"]) for r in reports)

    if args.json:
        print(json.dumps(reports if len(reports) > 1 else reports[0], ensure_ascii=False, indent=2))
    else:
        for r in reports:
            m = r["metrics"]
            size_mib = m["bytes"] / MIB
            status = "通过" if r["ok"] and not (args.strict and r["warnings"]) else "未通过"
            extra_mod = f"，完整模块 {m['full_theme_modules']}" if m.get("full_theme_modules") else ""
            extra_dyn = f"，动态组 {m['dynamic_icons']}" if m.get("dynamic_icons") else ""
            print(f"[{status}] {Path(r['file']).name}（{r['format']}，{size_mib:.2f} MiB，{m['entries']} 条目，{m['icons']} 图标{extra_dyn}{extra_mod}）")
            for w in r["warnings"]:
                print(f"  [提示] {w}")
            for e in r["errors"]:
                print(f"  [错误] {e}")
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
