import React, { useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { useTaskStore } from './stores/taskStore'
import { formatSpeed } from './lib/format'

// 迷你悬浮窗：320×64 永远置顶
export const MiniApp: React.FC = () => {
  const { tasks, startPolling, stopPolling } = useTaskStore()
  const { t, i18n } = useTranslation()
  const isZh = (i18n.language || '').toLowerCase().startsWith('zh')

  useEffect(() => {
    startPolling()
    return () => { stopPolling() }
  }, [])

  const active = tasks.filter((t) => !t.trashed && t.status === 'downloading')
  const totalSpeed = active.reduce((sum, t) => sum + (t.speed || 0), 0)
  const totalDone = tasks.filter((t) => !t.trashed && t.status === 'done').length
  const totalAll = tasks.filter((t) => !t.trashed).length
  const overallPct = totalAll === 0 ? 0 : Math.round((totalDone / totalAll) * 100)

  const onShowMain = async () => {
    try {
      const { WebviewWindow } = await import('@tauri-apps/api/webviewWindow')
      const main = await WebviewWindow.getByLabel('main')
      if (main) {
        await main.show()
        await main.unminimize()
        await main.setFocus()
      }
      const mini = await WebviewWindow.getByLabel('mini')
      if (mini) await mini.hide()
    } catch (e) {
      console.error(e)
    }
  }

  return (
    <div
      data-tauri-drag-region
      onDoubleClick={onShowMain}
      style={{
        width: '100vw',
        height: '100vh',
        background: 'var(--bg-elevated)',
        backdropFilter: 'blur(20px)',
        borderRadius: 12,
        border: '1px solid var(--border-strong)',
        boxShadow: '0 8px 32px rgba(0,0,0,0.25)',
        color: 'var(--text-primary)',
        display: 'flex',
        alignItems: 'center',
        padding: '0 14px',
        gap: 12,
        cursor: 'grab',
        userSelect: 'none',
        fontFamily: '-apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif',
      }}
    >
      {/* Logo */}
      <div
        style={{
          width: 36,
          height: 36,
          borderRadius: 8,
          background: 'rgba(99,102,241,0.12)',
          border: '1px solid rgba(139,92,246,0.3)',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          flexShrink: 0,
        }}
      >
        <svg width="24" height="24" viewBox="0 0 512 512" fill="none">
          <defs>
            <linearGradient id="mini-logo-bg" x1="0" y1="0" x2="1" y2="1">
              <stop offset="0%" stopColor="#9333ea" />
              <stop offset="52%" stopColor="#6d28d9" />
              <stop offset="100%" stopColor="#3730a3" />
            </linearGradient>
          </defs>
          <rect width="512" height="512" rx="116" fill="url(#mini-logo-bg)" />
          <path d="M128 192 V282 C128 349 183 398 256 398 C329 398 384 349 384 282 V192" fill="none" stroke="#fff" strokeWidth="52" strokeLinecap="round" />
          <path d="M256 106 V254" fill="none" stroke="#fff" strokeWidth="44" strokeLinecap="round" />
          <path d="M196 202 L256 266 L316 202" fill="none" stroke="#fff" strokeWidth="44" strokeLinecap="round" strokeLinejoin="round" />
          <circle cx="256" cy="336" r="17" fill="#ddd6fe" />
        </svg>
      </div>

      {/* 速度 + 任务计数 */}
      <div style={{ flex: 1, minWidth: 0 }} onDoubleClick={onShowMain}>
        <div style={{ display: 'flex', alignItems: 'baseline', gap: 6 }}>
          <span
            style={{
              fontSize: 16,
              fontWeight: 700,
              color: active.length > 0 ? '#10b981' : '#94a3b8',
              fontVariantNumeric: 'tabular-nums',
            }}
          >
            {active.length > 0 ? formatSpeed(totalSpeed) : (isZh ? '空闲' : 'Idle')}
          </span>
          {active.length > 0 && <span style={{ fontSize: 10, color: '#94a3b8' }}>·  {active.length} {t('sidebar.downloading')}</span>}
        </div>
        <div
          style={{
            height: 4,
            background: 'rgba(99,102,241,0.15)',
            borderRadius: 2,
            overflow: 'hidden',
            marginTop: 6,
          }}
        >
          <div
            style={{
              height: '100%',
              width: `${overallPct}%`,
              background: 'linear-gradient(90deg, #6366f1, #8b5cf6)',
              transition: 'width 0.3s',
            }}
          />
        </div>
      </div>

      {/* 展开按钮 */}
      <button
        onClick={onShowMain}
        title={t('tray.show')}
        style={{
          width: 28,
          height: 28,
          borderRadius: 6,
          border: '1px solid rgba(255,255,255,0.1)',
          background: 'rgba(255,255,255,0.04)',
          color: '#94a3b8',
          cursor: 'pointer',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          flexShrink: 0,
        }}
        onMouseEnter={(e) => { e.currentTarget.style.background = 'rgba(99,102,241,0.15)'; e.currentTarget.style.color = '#fff' }}
        onMouseLeave={(e) => { e.currentTarget.style.background = 'rgba(255,255,255,0.04)'; e.currentTarget.style.color = '#94a3b8' }}
      >
        <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
          <polyline points="15 3 21 3 21 9" />
          <polyline points="9 21 3 21 3 15" />
          <line x1="21" y1="3" x2="14" y2="10" />
          <line x1="3" y1="21" x2="10" y2="14" />
        </svg>
      </button>
    </div>
  )
}
