import qrcode from 'qrcode-generator'
import { useMemo } from 'react'
import { useTypeMap } from '@/hooks/queries'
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
      <path d={cells.d} fill="#12181C" />
    </svg>
  )
}

/** One label as in the prototype: colour stripe, real QR code, number and name. */
function LabelCell({ loc, x, y, w, h, baseUrl }: { loc: Location; x: number; y: number; w: number; h: number; baseUrl: string }) {
  const types = useTypeMap()
  const color = (loc.type_id && types.get(loc.type_id)?.color) || '#64748b'
  const pad = Math.min(w, h) * 0.1
  const stripe = Math.max(0.8, Math.min(w, h) * 0.05)
  const qr = Math.min(h - 2 * pad, w * 0.42)
  const tx = x + pad + stripe + pad * 0.8 + qr + pad * 0.8
  const tw = x + w - pad - tx
  const num = Math.min(h * 0.24, tw / (loc.number_label.length * 0.62))
  const name = Math.min(h * 0.15, 5.2)
  return (
    <g>
      <rect x={x + pad} y={y + pad} width={stripe} height={h - 2 * pad} rx={stripe / 2} fill={color} />
      <QrSvg text={`${baseUrl}/t/${loc.tag_token}`} x={x + pad + stripe + pad * 0.8} y={y + (h - qr) / 2} size={qr} />
      <foreignObject x={tx} y={y + pad} width={Math.max(1, tw)} height={h - 2 * pad}>
        <div style={{ height: '100%', display: 'flex', flexDirection: 'column', justifyContent: 'center', fontFamily: 'Inter Variable, Inter, Helvetica, Arial, sans-serif', color: '#12181C' }}>
          <div style={{ fontSize: num, fontWeight: 800, lineHeight: 1.1, whiteSpace: 'nowrap' }}>{loc.number_label}</div>
          <div style={{ fontSize: name, color: '#3D4850', lineHeight: 1.2, overflow: 'hidden', overflowWrap: 'anywhere', display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical' }}>
            {loc.name}
          </div>
        </div>
      </foreignObject>
    </g>
  )
}

/** On-screen preview of one sheet in its real proportions; the PDF is rendered by the server. */
export function LabelSheet({ layout, cells, baseUrl, outline, index }: {
  layout: LabelLayout
  cells: (Location | 'skip' | null)[]
  baseUrl: string
  outline?: boolean
  index?: number
}) {
  const per = layout.cols * layout.rows
  return (
    <svg
      viewBox={`0 0 ${layout.page_w} ${layout.page_h}`}
      className="w-full max-w-[460px] bg-white shadow-sheet"
      style={{ aspectRatio: `${layout.page_w} / ${layout.page_h}` }}
      role="img"
      aria-label={`Vorschau Bogen ${(index ?? 0) + 1}`}
    >
      {Array.from({ length: per }, (_, i) => {
        const row = Math.floor(i / layout.cols)
        const col = i % layout.cols
        const x = layout.margin_left + col * (layout.label_w + layout.gap_x)
        const y = layout.margin_top + row * (layout.label_h + layout.gap_y)
        const loc = cells[i]
        return (
          <g key={i}>
            <rect
              x={x}
              y={y}
              width={layout.label_w}
              height={layout.label_h}
              fill={loc === 'skip' ? '#F4F6F7' : '#fff'}
              stroke={outline && loc && loc !== 'skip' ? '#A9B5BB' : '#E3E8EA'}
              strokeWidth={0.3}
              strokeDasharray={outline && loc && loc !== 'skip' ? undefined : '1.2 0.8'}
            />
            {loc === 'skip' && (
              <text x={x + layout.label_w / 2} y={y + layout.label_h / 2} textAnchor="middle" dominantBaseline="central" fontSize={Math.min(4.2, layout.label_h * 0.14)} fill="#A9B5BB" fontFamily="Inter Variable, Inter, sans-serif">
                benutzt
              </text>
            )}
            {loc && loc !== 'skip' && <LabelCell loc={loc} x={x} y={y} w={layout.label_w} h={layout.label_h} baseUrl={baseUrl} />}
          </g>
        )
      })}
    </svg>
  )
}
