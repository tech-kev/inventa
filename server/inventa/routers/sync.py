"""Sync API for the app."""

from __future__ import annotations

from fastapi import APIRouter, Depends, Query
from pydantic import BaseModel, Field
from sqlalchemy.orm import Session

from .. import auth
from ..db import get_db
from ..services import sync

router = APIRouter(prefix="/api/sync", tags=["sync"])


@router.get("/pull")
def pull(
    since: int = Query(default=0, ge=0),
    limit: int = Query(default=500, ge=1, le=2000),
    _: auth.Principal = Depends(auth.current),
    db: Session = Depends(get_db),
):
    return sync.pull(db, since, limit)


class PushIn(BaseModel):
    ops: list[dict] = Field(max_length=500)


@router.post("/push")
def push(body: PushIn, p: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    return {"results": sync.push(db, p, body.ops)}
