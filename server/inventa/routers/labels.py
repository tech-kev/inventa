"""Label sheet PDF."""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException
from fastapi.responses import Response
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import auth
from .. import settings_store as st
from ..db import get_db
from ..models import Location, LocationType
from ..services import labels as lbl
from ..services import locations as loc_svc

router = APIRouter(prefix="/api/labels", tags=["labels"])


class LabelRequest(BaseModel):
    location_ids: list[str] = Field(min_length=1, max_length=2000)
    template: str | None = None  # template key, "custom", or None = saved setting
    custom: dict | None = None
    start_position: int = Field(default=1, ge=1)
    copies: int = Field(default=1, ge=1, le=2)
    outline: bool = False


def resolve_layout(db: Session, template: str | None, custom: dict | None) -> lbl.Layout:
    key = template or st.get(db, "label_template")
    if key == "custom":
        data = custom or st.get(db, "label_custom")
    elif key in st.LABEL_TEMPLATES:
        data = st.LABEL_TEMPLATES[key]
    else:
        raise HTTPException(422, "Unbekannte Etikettenvorlage.")
    try:
        layout = lbl.Layout.from_dict({k: float(v) for k, v in data.items() if k != "name"})
        layout.cols, layout.rows = int(layout.cols), int(layout.rows)
        layout.validate()
    except (TypeError, ValueError, KeyError) as e:
        raise HTTPException(422, str(e) or "Ungültige Etikettenmaße.") from e
    return layout


@router.post("/pdf")
def labels_pdf(body: LabelRequest, _: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    layout = resolve_layout(db, body.template, body.custom)
    base = st.public_base_url(db)
    if not base:
        raise HTTPException(409, "Bitte zuerst die Basis-URL in den Einstellungen setzen.")
    types = {t.id: t for t in db.scalars(select(LocationType))}
    locs = {
        loc.id: loc
        for loc in db.scalars(select(Location).where(Location.id.in_(body.location_ids), Location.deleted_at.is_(None)))
    }
    labels = []
    for lid in body.location_ids:  # keep the caller's order
        loc = locs.get(lid)
        if loc is None:
            continue
        t = types.get(loc.type_id) if loc.type_id else None
        labels.append(
            lbl.Label(
                number=loc_svc.format_number(loc.number),
                name=loc.name,
                type_name=t.name if t else "",
                icon=t.icon if t else "package",
                color=t.color if t else "#64748b",
                url=f"{base}/t/{loc.tag_token}",
            )
        )
    if not labels:
        raise HTTPException(404, "Keine Orte gefunden.")
    pdf = lbl.render_pdf(labels, layout, body.start_position, body.copies, body.outline)
    return Response(pdf, media_type="application/pdf",
                    headers={"Content-Disposition": 'inline; filename="inventa-etiketten.pdf"'})


@router.get("/templates")
def label_templates(_: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    return {
        "templates": st.LABEL_TEMPLATES,
        "default": st.get(db, "label_template"),
        "custom": st.get(db, "label_custom"),
    }
