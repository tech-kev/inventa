import type { Location } from './types'

/** parent id (null = top level) → children sorted by number. */
export function buildChildren(locations: Location[]): Map<string | null, Location[]> {
  const ids = new Set(locations.map((l) => l.id))
  const map = new Map<string | null, Location[]>()
  for (const l of locations) {
    const key = l.parent_id && ids.has(l.parent_id) ? l.parent_id : null
    if (!map.has(key)) map.set(key, [])
    map.get(key)!.push(l)
  }
  for (const list of map.values()) list.sort((a, b) => a.number - b.number)
  return map
}

/** Item count including all sub-locations. */
export function totals(children: Map<string | null, Location[]>): Map<string, number> {
  const out = new Map<string, number>()
  const visit = (l: Location, seen: Set<string>): number => {
    if (seen.has(l.id)) return 0
    seen.add(l.id)
    let n = l.item_count ?? 0
    for (const c of children.get(l.id) ?? []) n += visit(c, seen)
    out.set(l.id, n)
    return n
  }
  for (const root of children.get(null) ?? []) visit(root, new Set())
  return out
}

/** All descendants of `id` (without `id`). */
export function descendants(children: Map<string | null, Location[]>, id: string): Set<string> {
  const out = new Set<string>()
  const stack = [...(children.get(id) ?? [])]
  while (stack.length) {
    const l = stack.pop()!
    if (out.has(l.id)) continue
    out.add(l.id)
    stack.push(...(children.get(l.id) ?? []))
  }
  return out
}

/** `id` plus all its descendants: the locations it cannot be moved into. */
export function selfAndDescendants(locations: Location[], id: string): Set<string> {
  const out = descendants(buildChildren(locations), id)
  out.add(id)
  return out
}

/** "Keller › Regal 2 › #012 Elektro" for every location. */
export function locationPathMap(locations: Location[]): Map<string, string> {
  const byId = new Map(locations.map((l) => [l.id, l]))
  const out = new Map<string, string>()
  for (const l of locations) {
    const parts: string[] = []
    let cur: Location | undefined = l
    const seen = new Set<string>()
    while (cur && !seen.has(cur.id)) {
      seen.add(cur.id)
      parts.unshift(cur === l ? `${cur.number_label} ${cur.name}`.trim() : cur.name || cur.number_label)
      cur = cur.parent_id ? byId.get(cur.parent_id) : undefined
    }
    out.set(l.id, parts.join(' › '))
  }
  return out
}

/** Ancestor ids of `id`, root first. */
export function ancestorIds(locations: Location[], id: string | null | undefined): string[] {
  const byId = new Map(locations.map((l) => [l.id, l]))
  const out: string[] = []
  let cur = id ? byId.get(id) : undefined
  const seen = new Set<string>()
  while (cur?.parent_id && !seen.has(cur.parent_id)) {
    seen.add(cur.parent_id)
    out.unshift(cur.parent_id)
    cur = byId.get(cur.parent_id)
  }
  return out
}
