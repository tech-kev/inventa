"""Label sheets (PDF) for locations: big number, name, type icon and QR code."""

from __future__ import annotations

import io
import re
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path

from reportlab.graphics import renderPDF
from reportlab.graphics.barcode.qr import QrCodeWidget
from reportlab.graphics.shapes import Drawing
from reportlab.lib.colors import HexColor
from reportlab.lib.units import mm
from reportlab.pdfbase.pdfmetrics import stringWidth
from reportlab.pdfgen.canvas import Canvas

ICON_DIR = Path(__file__).resolve().parent.parent / "assets" / "icons"
FONT = "Helvetica"
FONT_BOLD = "Helvetica-Bold"


@dataclass
class Layout:
    page_w: float
    page_h: float
    label_w: float
    label_h: float
    cols: int
    rows: int
    margin_left: float
    margin_top: float
    gap_x: float = 0
    gap_y: float = 0

    @classmethod
    def from_dict(cls, d: dict) -> Layout:
        return cls(**{k: d[k] for k in cls.__dataclass_fields__ if k in d})

    @property
    def per_page(self) -> int:
        return self.cols * self.rows

    def validate(self) -> None:
        if self.cols < 1 or self.rows < 1 or self.label_w <= 0 or self.label_h <= 0:
            raise ValueError("Ungültige Etikettenmaße.")
        right = self.margin_left + self.cols * self.label_w + (self.cols - 1) * self.gap_x
        bottom = self.margin_top + self.rows * self.label_h + (self.rows - 1) * self.gap_y
        if right > self.page_w + 0.5 or bottom > self.page_h + 0.5:
            raise ValueError("Die Etiketten passen nicht auf die Seite.")

    def cell_origin(self, index: int) -> tuple[float, float]:
        """Bottom-left corner (mm, PDF coordinates) of cell `index` on a page."""
        row, col = divmod(index, self.cols)
        x = self.margin_left + col * (self.label_w + self.gap_x)
        top = self.margin_top + row * (self.label_h + self.gap_y)
        return x, self.page_h - top - self.label_h


@dataclass
class Label:
    number: str
    name: str
    type_name: str
    icon: str
    color: str
    url: str


@lru_cache(maxsize=64)
def _icon_drawing(icon: str) -> Drawing | None:
    """Lucide SVG with white strokes, scaled later."""
    from svglib.svglib import svg2rlg

    path = ICON_DIR / f"{icon}.svg"
    if not re.fullmatch(r"[a-z0-9-]+", icon) or not path.exists():
        path = ICON_DIR / "package.svg"
    svg = path.read_text().replace('stroke="currentColor"', 'stroke="#ffffff"')
    return svg2rlg(io.BytesIO(svg.encode()))


def _draw_icon(c: Canvas, label: Label, x: float, y: float, size: float) -> None:
    c.setFillColor(HexColor(label.color))
    c.roundRect(x, y, size, size, size * 0.18, stroke=0, fill=1)
    drawing = _icon_drawing(label.icon)
    if drawing is None:
        return
    pad = size * 0.16
    scale = (size - 2 * pad) / max(drawing.width, drawing.height)
    c.saveState()
    c.translate(x + pad, y + pad)
    c.scale(scale, scale)
    renderPDF.draw(drawing, c, 0, 0)
    c.restoreState()


def _draw_qr(c: Canvas, url: str, x: float, y: float, size: float) -> None:
    widget = QrCodeWidget(url, barLevel="M", barBorder=0)
    x0, y0, x1, y1 = widget.getBounds()
    w, h = x1 - x0, y1 - y0
    d = Drawing(size, size, transform=[size / w, 0, 0, size / h, 0, 0])
    d.add(widget)
    renderPDF.draw(d, c, x, y)


def _fit_font(text: str, font: str, max_w: float, max_size: float, min_size: float) -> float:
    size = max_size
    while size > min_size and stringWidth(text, font, size) > max_w:
        size -= 0.5
    return size


def _wrap(text: str, font: str, size: float, max_w: float, max_lines: int) -> list[str]:
    words = text.split()
    lines: list[str] = []
    cur = ""
    for w in words:
        trial = f"{cur} {w}".strip()
        if stringWidth(trial, font, size) <= max_w:
            cur = trial
            continue
        if cur:
            lines.append(cur)
        cur = w
        if len(lines) == max_lines:
            break
    if cur and len(lines) < max_lines:
        lines.append(cur)
    if len(lines) == max_lines and " ".join(lines) != " ".join(words):
        last = lines[-1]
        while last and stringWidth(last + "…", font, size) > max_w:
            last = last[:-1]
        lines[-1] = last.rstrip() + "…"
    # Hard-cut words longer than the line.
    out = []
    for line in lines:
        while stringWidth(line, font, size) > max_w and len(line) > 1:
            line = line[:-2] + "…"
        out.append(line)
    return out


def draw_label(c: Canvas, label: Label, x: float, y: float, w: float, h: float) -> None:
    """Draw one label into the box (points, bottom-left origin)."""
    pad = min(w, h) * 0.08
    qr = min(h - 2 * pad, w * 0.45)
    _draw_qr(c, label.url, x + pad, y + (h - qr) / 2, qr)

    tx = x + 2 * pad + qr
    tw = x + w - pad - tx
    top = y + h - pad

    icon = min(tw * 0.32, h * 0.3)
    num_size = _fit_font(label.number, FONT_BOLD, tw - icon - pad * 0.6, max_size=h * 0.36, min_size=6)
    row_h = max(icon, num_size * 0.8)
    _draw_icon(c, label, tx, top - row_h + (row_h - icon) / 2, icon)
    c.setFillColorRGB(0, 0, 0)
    c.setFont(FONT_BOLD, num_size)
    c.drawString(tx + icon + pad * 0.6, top - row_h + (row_h - num_size * 0.72) / 2, label.number)

    name_size = max(5.0, min(h * 0.13, 11.0))
    longest = max(label.name.split(), key=lambda wd: stringWidth(wd, FONT_BOLD, name_size), default="")
    if longest:
        name_size = _fit_font(longest, FONT_BOLD, tw, name_size, max(5.0, name_size * 0.7))
    remaining = top - row_h - pad * 0.6 - (y + pad)
    max_lines = max(1, int(remaining // (name_size * 1.15)) - (1 if remaining > name_size * 3 else 0))
    lines = _wrap(label.name, FONT_BOLD, name_size, tw, min(max_lines, 3)) if label.name else []
    cy = top - row_h - pad * 0.6 - name_size
    c.setFont(FONT_BOLD, name_size)
    for line in lines:
        c.drawString(tx, cy, line)
        cy -= name_size * 1.15
    type_size = max(4.5, name_size * 0.75)
    if label.type_name and cy - type_size * 0.2 >= y + pad * 0.5:
        c.setFont(FONT, type_size)
        c.setFillColorRGB(0.35, 0.35, 0.35)
        c.drawString(tx, max(cy, y + pad), label.type_name)


def render_pdf(labels: list[Label], layout: Layout, start_position: int = 1, copies: int = 1,
               outline: bool = False) -> bytes:
    """`start_position` is 1-based and skips used cells on the first sheet."""
    layout.validate()
    buf = io.BytesIO()
    c = Canvas(buf, pagesize=(layout.page_w * mm, layout.page_h * mm))
    c.setTitle("Inventa Etiketten")
    c.setAuthor("Inventa")
    sequence = [lab for lab in labels for _ in range(max(1, copies))]
    slot = max(0, min(start_position - 1, layout.per_page - 1))
    for lab in sequence:
        if slot >= layout.per_page:
            c.showPage()
            slot = 0
        cx, cy = layout.cell_origin(slot)
        if outline:
            c.setStrokeColorRGB(0.8, 0.8, 0.8)
            c.setLineWidth(0.3)
            c.rect(cx * mm, cy * mm, layout.label_w * mm, layout.label_h * mm)
        draw_label(c, lab, cx * mm, cy * mm, layout.label_w * mm, layout.label_h * mm)
        slot += 1
    c.showPage()
    c.save()
    return buf.getvalue()


__all__ = ["Label", "Layout", "render_pdf"]
