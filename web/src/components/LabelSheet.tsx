import qrcode from 'qrcode-generator'
import { useMemo } from 'react'
import { useTypeMap } from '@/hooks/queries'
import { iconFor } from '@/lib/icons'
import type { Location } from '@/lib/types'
import type { LabelLayout } from '@/pages/settings/useSettings'

function QrSvg({ text, x, y, size }: { text: string; x: number; y: number; size: number }) {
  const cells = useMemo(() => {
    const qr = qrcode(0, 'M')
    qr.addData(text)
    qr.make()
    const n = qr.getModuleCount()
    const rects: string[] = []
    for (let r = 0; r < n; r++) for (let c = 0; c < n; c++) if (qr.isDark(r, c)) rects.push(`M${c} ${r}h1v1h-1z`)
    return { n, d: rects.join('') }
  }, [text])
  return (
    <svg x={x} y={y} width={size} height={size} viewBox={`0 0 ${cells.n} ${cells.n}`} shapeRendering="crispEdges">
      <path d={cells.d} fill="#000" />
    </svg>
  )
}

function LabelCell({ loc, x, y, w, h, baseUrl }: { loc: Location; x: number; y: number; w: number; h: number; baseUrl: string }) {
  const types = useTypeMap()
  const t = loc.type_id ? types.get(loc.type_id) : undefined
  const Icon = iconFor(t?.icon)
  const pad = Math.min(w, h) * 0.08
  const qr = Math.min(h - 2 * pad, w * 0.45)
  const tx = x + 2 * pad + qr
  const tw = x + w - pad - tx
  const icon = Math.min(tw * 0.32, h * 0.3)
  const num = Math.min(h * 0.36, (tw - icon - pad * 0.6) / (loc.number_label.length * 0.62))
  const nameSize = Math.min(h * 0.13, 11 * 0.3528)
  return (
    <g>
      <QrSvg text={`${baseUrl}/t/${loc.tag_token}`} x={x + pad} y={y + (h - qr) / 2} size={qr} />
      <rect x={tx} y={y + pad} width={icon} height={icon} rx={icon * 0.18} fill={t?.color ?? '#64748b'} />
      <foreignObject x={tx + icon * 0.16} y={y + pad + icon * 0.16} width={icon * 0.68} height={icon * 0.68}>
        <Icon color="#fff" width="100%" height="100%" strokeWidth={2} />
      </foreignObject>
      <text x={tx + icon + pad * 0.6} y={y + pad + icon * 0.5} dominantBaseline="central" fontSize={num} fontWeight={800} fontFamily="Helvetica, Arial, sans-serif">
        {loc.number_label}
      </text>
      <foreignObject x={tx} y={y + pad + icon + pad * 0.5} width={tw} height={h - icon - pad * 2.5}>
        <div style={{ fontSize: nameSize, fontWeight: 700, lineHeight: 1.15, fontFamily: 'Helvetica, Arial, sans-serif', overflow: 'hidden', overflowWrap: 'anywhere', display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical' }}>
          {loc.name}
        </div>
        <div style={{ fontSize: nameSize * 0.75, color: '#555', fontFamily: 'Helvetica, Arial, sans-serif' }}>{t?.name}</div>
      </foreignObject>
    </g>
  )
}

/** Approximate on-screen preview of one sheet; the PDF is rendered by the server. */
export function LabelSheet({ layout, cells, baseUrl }: { layout: LabelLayout; cells: (Location | 'skip' | null)[]; baseUrl: string }) {
  const per = layout.cols * layout.rows
  return (
    <svg viewBox={`0 0 ${layout.page_w} ${layout.page_h}`} className="w-full rounded-md bg-white shadow-md" role="img" aria-label="Vorschau des Etikettenbogens">
      {Array.from({ length: per }, (_, i) => {
        const row = Math.floor(i / layout.cols)
        const col = i % layout.cols
        const x = layout.margin_left + col * (layout.label_w + layout.gap_x)
        const y = layout.margin_top + row * (layout.label_h + layout.gap_y)
        const loc = cells[i]
        return (
          <g key={i}>
            <rect x={x} y={y} width={layout.label_w} height={layout.label_h} fill={loc === 'skip' ? '#e4e4e7' : 'none'} stroke="#d4d4d8" strokeWidth={0.25} rx={1} />
            {loc && loc !== 'skip' && <LabelCell loc={loc} x={x} y={y} w={layout.label_w} h={layout.label_h} baseUrl={baseUrl} />}
          </g>
        )
      })}
    </svg>
  )
}
