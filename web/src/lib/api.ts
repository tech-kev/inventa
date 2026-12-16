import { HEIC_MESSAGE, isHeic } from './upload'

export class ApiError extends Error {
  status: number
  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

type Json = Record<string, unknown> | unknown[]

async function request<T>(method: string, url: string, body?: Json | FormData): Promise<T> {
  const headers: Record<string, string> = { 'x-inventa-csrf': '1' }
  let payload: BodyInit | undefined
  if (body instanceof FormData) {
    // The server cannot decode HEIC/HEIF; fail early instead of uploading megabytes for a 4xx.
    for (const v of body.values()) if (v instanceof File && isHeic(v)) throw new ApiError(415, HEIC_MESSAGE)
    payload = body
  } else if (body !== undefined) {
    headers['content-type'] = 'application/json'
    payload = JSON.stringify(body)
  }
  let res: Response
  try {
    res = await fetch(url, { method, headers, body: payload, credentials: 'same-origin' })
  } catch {
    throw new ApiError(0, 'Server nicht erreichbar.')
  }
  if (!res.ok) {
    let message = `Fehler ${res.status}`
    try {
      const data = await res.json()
      if (typeof data.detail === 'string') message = data.detail
    } catch {
      /* not JSON */
    }
    if (res.status === 401 && !url.startsWith('/api/auth/') && !url.startsWith('/api/setup')) {
      window.dispatchEvent(new CustomEvent('inventa:unauthorized'))
    }
    throw new ApiError(res.status, message)
  }
  const type = res.headers.get('content-type') ?? ''
  return (type.includes('application/json') ? res.json() : res.blob()) as Promise<T>
}

export const api = {
  get: <T>(url: string) => request<T>('GET', url),
  post: <T>(url: string, body?: Json | FormData) => request<T>('POST', url, body ?? {}),
  patch: <T>(url: string, body: Json) => request<T>('PATCH', url, body),
  put: <T>(url: string, body: Json) => request<T>('PUT', url, body),
  del: <T>(url: string) => request<T>('DELETE', url),
}

/** Multipart upload of one file with progress (0..1); fetch cannot report upload progress. */
export function uploadFile<T>(url: string, file: File, onProgress: (fraction: number) => void): Promise<T> {
  return new Promise((resolve, reject) => {
    if (isHeic(file)) return reject(new ApiError(415, HEIC_MESSAGE))
    const xhr = new XMLHttpRequest()
    xhr.open('POST', url)
    xhr.setRequestHeader('x-inventa-csrf', '1')
    xhr.upload.onprogress = (e) => e.lengthComputable && onProgress(e.loaded / e.total)
    xhr.onerror = () => reject(new ApiError(0, 'Server nicht erreichbar.'))
    xhr.onload = () => {
      let data: { detail?: unknown } | null = null
      try {
        data = JSON.parse(xhr.responseText)
      } catch {
        /* not JSON */
      }
      if (xhr.status >= 200 && xhr.status < 300) return resolve(data as T)
      if (xhr.status === 401) window.dispatchEvent(new CustomEvent('inventa:unauthorized'))
      reject(new ApiError(xhr.status, typeof data?.detail === 'string' ? data.detail : `Fehler ${xhr.status}`))
    }
    const fd = new FormData()
    fd.append('file', file)
    xhr.send(fd)
  })
}

export function photoUrl(id: string, variant: 'thumb' | 'original' | 'ai' = 'thumb') {
  return `/api/photos/${id}/${variant}`
}

export function errorMessage(e: unknown): string {
  return e instanceof Error ? e.message : String(e)
}
