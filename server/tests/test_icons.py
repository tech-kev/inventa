"""Location icons: one catalog for server labels, web and app."""

import subprocess
import sys
from pathlib import Path

import pytest

from inventa.services import labels

ROOT = Path(__file__).resolve().parents[2]


def test_generated_icon_files_are_current():
    r = subprocess.run([sys.executable, str(ROOT / "scripts/gen_icons.py"), "--check"], capture_output=True, text=True)
    assert r.returncode == 0, r.stdout + r.stderr


@pytest.mark.parametrize("key", sorted(p.stem for p in labels.ICON_DIR.glob("*.svg")))
def test_label_icon_renders(key):
    layout = labels.Layout(page_w=210, page_h=297, label_w=70, label_h=37, cols=3, rows=8, margin_left=0, margin_top=0)
    label = labels.Label(number="#001", name="Test", type_name="Typ", icon=key, color="#059669", url="http://x/t/1")
    assert labels._icon_drawing(key) is not None
    assert labels.render_pdf([label], layout).startswith(b"%PDF")
