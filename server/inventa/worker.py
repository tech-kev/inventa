"""In-process background scheduler (asyncio tasks).

Jobs run in a thread so blocking DB or HTTP work never stalls the event loop.
Each job has its own interval; failures are logged and retried next round.
"""

from __future__ import annotations

import asyncio
import logging
from collections.abc import Callable
from dataclasses import dataclass, field

log = logging.getLogger("inventa.worker")


@dataclass
class Job:
    name: str
    func: Callable[[], None]
    interval_s: float
    initial_delay_s: float = 5
    wake: asyncio.Event = field(default_factory=asyncio.Event)


class Scheduler:
    def __init__(self) -> None:
        self.jobs: dict[str, Job] = {}
        self._tasks: list[asyncio.Task] = []

    def add(self, name: str, func: Callable[[], None], interval_s: float, initial_delay_s: float = 5) -> None:
        self.jobs[name] = Job(name, func, interval_s, initial_delay_s)

    def trigger(self, name: str) -> None:
        """Run a job as soon as possible (thread-safe)."""
        job = self.jobs.get(name)
        if job is None or not self._tasks:
            return
        loop = self._tasks[0].get_loop()
        loop.call_soon_threadsafe(job.wake.set)

    async def _run(self, job: Job) -> None:
        await asyncio.sleep(job.initial_delay_s)
        while True:
            try:
                await asyncio.to_thread(job.func)
            except Exception:  # noqa: BLE001 - keep the loop alive
                log.exception("Background job %s failed", job.name)
            job.wake.clear()
            try:
                await asyncio.wait_for(job.wake.wait(), timeout=job.interval_s)
            except TimeoutError:
                pass

    def start(self) -> None:
        for job in self.jobs.values():
            self._tasks.append(asyncio.create_task(self._run(job), name=f"job:{job.name}"))

    async def stop(self) -> None:
        for t in self._tasks:
            t.cancel()
        await asyncio.gather(*self._tasks, return_exceptions=True)
        self._tasks.clear()


scheduler = Scheduler()
