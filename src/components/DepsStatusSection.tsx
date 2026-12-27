import React, { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'

const API_BASE = 'http://127.0.0.1:19543'

interface DepInfo {
  installed: boolean
  path: string
  version: string
}

interface DepsStatusResponse {
  app_store_edition?: boolean
  deps: {
    yt_dlp?: DepInfo
    ffmpeg?: DepInfo
  }
}

export const DepsStatusSection: React.FC = () => {
  const { i18n } = useTranslation()
  const isZh = (i18n.language || '').toLowerCase().startsWith('zh')
  const [status, setStatus] = useState<DepsStatusResponse | null>(null)
  const [installing, setInstalling] = useState(false)
  const [message, setMessage] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)

  const refresh = async () => {
    try {
      const res = await fetch(`${API_BASE}/deps/status`)
      if (res.ok) {
        setStatus((await res.json()) as DepsStatusResponse)
      }
    } catch {
      // daemon offline
    }
  }

  useEffect(() => {
    refresh()
  }, [])

  if (!status || status.app_store_edition) return null

  const ytdlp = status.deps?.yt_dlp
  const ffmpeg = status.deps?.ffmpeg

  const installYtdlp = async () => {
    setInstalling(true)
    setError(null)
    setMessage(isZh ? '正在从 GitHub 下载官方 yt-dlp…' : 'Downloading official yt-dlp from GitHub…')
    try {
      const res = await fetch(`${API_BASE}/deps/install`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ name: 'yt-dlp' }),
      })
      const body = (await res.json().catch(() => ({}))) as { error?: string; path?: string }
      if (!res.ok) {
        throw new Error(body.error || `HTTP ${res.status}`)
      }
      setMessage(isZh ? 'yt-dlp 安装完成！' : 'yt-dlp installed successfully!')
      await refresh()
    } catch (e) {
      setError(String((e as Error)?.message || e))
      setMessage(null)
    } finally {
      setInstalling(false)
    }
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
      <DepRow
        name="yt-dlp"
        desc={isZh ? '支持 YouTube / B站 / X / TikTok 等 1000+ 视频网站' : 'Required for 1000+ video sites'}
        info={ytdlp}
        isZh={isZh}
        action={
          <button
            type="button"
            disabled={installing}
            onClick={installYtdlp}
            style={{
              padding: '5px 12px',
              borderRadius: 6,
              border: 'none',
              background: 'linear-gradient(135deg, #6366f1, #8b5cf6)',
              color: '#fff',
              fontSize: 12,
              fontWeight: 600,
              cursor: installing ? 'wait' : 'pointer',
              whiteSpace: 'nowrap',
            }}
          >
            {installing
              ? isZh
                ? '安装中…'
                : 'Installing…'
              : ytdlp?.installed
              ? isZh
                ? '更新'
                : 'Update'
              : isZh
              ? '一键安装'
              : 'Install'}
          </button>
        }
      />
      <DepRow
        name="ffmpeg"
        desc={isZh ? '用于合并高清音视频流（HLS/DASH/yt-dlp）' : 'Used to mux HD audio/video streams'}
        info={ffmpeg}
        isZh={isZh}
        action={
          !ffmpeg?.installed ? (
            <code
              style={{
                fontSize: 11,
                padding: '4px 8px',
                borderRadius: 6,
                background: 'var(--bg-card)',
                border: '1px solid var(--border)',
                color: 'var(--text-secondary)',
              }}
            >
              brew install ffmpeg
            </code>
          ) : undefined
        }
      />
      {message && <div style={{ fontSize: 12, color: 'var(--primary)' }}>{message}</div>}
      {error && <div style={{ fontSize: 12, color: '#ef4444' }}>{error}</div>}
    </div>
  )
}

const DepRow: React.FC<{
  name: string
  desc: string
  info?: DepInfo
  isZh: boolean
  action?: React.ReactNode
}> = ({ name, desc, info, isZh, action }) => (
  <div
    style={{
      display: 'flex',
      alignItems: 'center',
      justifyContent: 'space-between',
      gap: 12,
      padding: '10px 12px',
      background: 'var(--bg-card)',
      border: '1px solid var(--border)',
      borderRadius: 8,
    }}
  >
    <div style={{ minWidth: 0 }}>
      <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
        <strong style={{ fontSize: 13, color: 'var(--text-primary)' }}>{name}</strong>
        <span
          style={{
            fontSize: 11,
            fontWeight: 600,
            padding: '1px 7px',
            borderRadius: 999,
            background: info?.installed ? 'rgba(16,185,129,0.14)' : 'rgba(245,158,11,0.14)',
            color: info?.installed ? '#10b981' : '#f59e0b',
          }}
        >
          {info?.installed
            ? info.version
              ? `${isZh ? '已安装' : 'Installed'} · ${info.version.slice(0, 20)}`
              : isZh
              ? '已安装'
              : 'Installed'
            : isZh
            ? '未安装'
            : 'Missing'}
        </span>
      </div>
      <div style={{ fontSize: 11, color: 'var(--text-muted)', marginTop: 2 }}>{desc}</div>
    </div>
    {action}
  </div>
)
