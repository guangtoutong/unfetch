import React, { useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useTaskStore } from '../stores/taskStore'
import { useSettingsStore } from '../stores/settingsStore'
import { useThemeStore } from '../stores/themeStore'
import { THEMES } from '../themes/themes'
import {
  classifyUrl,
  filterUrlsByCategory,
  parseSmartCommand,
  type LinkCategory,
} from '../lib/commandParser'

interface CommandPaletteProps {
  open: boolean
  onClose: () => void
  onOpenAddDialog: () => void
}

const CATEGORIES: { id: LinkCategory; zh: string; en: string }[] = [
  { id: 'all', zh: '全部', en: 'All' },
  { id: 'video', zh: '视频', en: 'Video' },
  { id: 'magnet', zh: '磁力', en: 'Magnet' },
  { id: 'archive', zh: '压缩包/镜像', en: 'Archives' },
  { id: 'document', zh: '文档', en: 'Docs' },
  { id: 'image', zh: '图片', en: 'Images' },
]

export const CommandPalette: React.FC<CommandPaletteProps> = ({
  open,
  onClose,
  onOpenAddDialog,
}) => {
  const { i18n } = useTranslation()
  const isZh = (i18n.language || '').toLowerCase().startsWith('zh')
  const [input, setInput] = useState('')
  const [category, setCategory] = useState<LinkCategory>('all')
  const [busy, setBusy] = useState(false)
  const [toast, setToast] = useState<string | null>(null)
  const inputRef = useRef<HTMLTextAreaElement>(null)

  const { addTask, pauseAll, resumeAll, emptyTrash, setFilter } = useTaskStore()
  const { setOpen } = useSettingsStore()
  const { setTheme, themeId } = useThemeStore()

  useEffect(() => {
    if (open) {
      setInput('')
      setCategory('all')
      setToast(null)
      setTimeout(() => inputRef.current?.focus(), 20)
    }
  }, [open])

  useEffect(() => {
    if (!open) return
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [open, onClose])

  const parsed = useMemo(() => parseSmartCommand(input, isZh), [input, isZh])
  const visibleUrls = useMemo(
    () => filterUrlsByCategory(parsed.urls, category),
    [parsed.urls, category],
  )

  const categoryCounts = useMemo(() => {
    const counts: Record<LinkCategory, number> = {
      all: parsed.urls.length,
      video: 0,
      archive: 0,
      document: 0,
      image: 0,
      magnet: 0,
    }
    for (const u of parsed.urls) {
      const c = classifyUrl(u)
      if (c !== 'all') counts[c]++
    }
    return counts
  }, [parsed.urls])

  if (!open) return null

  const runQueueUrls = async () => {
    if (visibleUrls.length === 0 || busy) return
    setBusy(true)
    let ok = 0
    for (const url of visibleUrls) {
      try {
        await addTask({
          url,
          priority: parsed.priority,
          quality: parsed.quality,
          threads: parsed.threads,
          play_after: parsed.playAfter,
          start_at: parsed.startAt,
        })
        ok++
      } catch (e) {
        console.error('command palette add failed:', e)
      }
    }
    setBusy(false)
    setToast(isZh ? `已添加 ${ok} 个任务` : `Queued ${ok} task(s)`)
    setTimeout(() => onClose(), 420)
  }

  const actions = [
    {
      label: isZh ? '打开完整添加任务窗口' : 'Open full Add Task dialog',
      hint: 'URL / Torrent / Mirrors',
      run: () => {
        onClose()
        onOpenAddDialog()
      },
    },
    {
      label: isZh ? '暂停全部任务' : 'Pause all active tasks',
      hint: 'pause all',
      run: () => {
        pauseAll().catch(console.error)
        onClose()
      },
    },
    {
      label: isZh ? '恢复全部任务' : 'Resume all paused tasks',
      hint: 'resume all',
      run: () => {
        resumeAll().catch(console.error)
        onClose()
      },
    },
    {
      label: isZh ? '清空回收站' : 'Empty trash',
      hint: 'trash',
      run: () => {
        emptyTrash().catch(console.error)
        onClose()
      },
    },
    {
      label: isZh ? '查看已完成任务' : 'Filter: Done',
      hint: 'done',
      run: () => {
        setFilter('done')
        onClose()
      },
    },
    {
      label: isZh ? '查看下载中任务' : 'Filter: Active',
      hint: 'active',
      run: () => {
        setFilter('downloading')
        onClose()
      },
    },
    {
      label: isZh ? '打开设置与依赖安装' : 'Open Settings & Dependencies',
      hint: 'settings',
      run: () => {
        setOpen(true)
        onClose()
      },
    },
    ...THEMES.map((th) => ({
      label: isZh ? `切换主题：${th.name}` : `Theme: ${th.name}`,
      hint: th.id === themeId ? (isZh ? '当前' : 'Active') : th.id,
      run: () => {
        setTheme(th.id)
        onClose()
      },
    })),
  ]

  const q = input.trim().toLowerCase()
  const filteredActions =
    parsed.urls.length > 0
      ? []
      : q
      ? actions.filter(
          (a) =>
            a.label.toLowerCase().includes(q) || a.hint.toLowerCase().includes(q),
        )
      : actions

  return (
    <div
      onClick={onClose}
      style={{
        position: 'fixed',
        inset: 0,
        zIndex: 1200,
        background: 'rgba(10, 10, 18, 0.46)',
        backdropFilter: 'blur(6px)',
        display: 'flex',
        alignItems: 'flex-start',
        justifyContent: 'center',
        paddingTop: '12vh',
      }}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        style={{
          width: 'min(660px, 92vw)',
          maxHeight: '74vh',
          display: 'flex',
          flexDirection: 'column',
          background: 'var(--bg-elevated)',
          border: '1px solid var(--border-strong)',
          borderRadius: 14,
          boxShadow: '0 24px 64px rgba(0, 0, 0, 0.36)',
          overflow: 'hidden',
        }}
      >
        {/* 输入框 */}
        <div
          style={{
            padding: '14px 16px',
            borderBottom: '1px solid var(--border)',
            display: 'flex',
            flexDirection: 'column',
            gap: 8,
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
            <span style={{ fontSize: 12, fontWeight: 600, color: 'var(--primary)' }}>
              ⌘K · {isZh ? '智能下载命令框' : 'Smart Command Palette'}
            </span>
            <span style={{ fontSize: 11, color: 'var(--text-muted)' }}>
              {isZh ? '粘贴 URL / 网页文本，或输入指令' : 'Paste URLs / text, or type a command'}
            </span>
          </div>
          <textarea
            ref={inputRef}
            rows={parsed.urls.length > 1 ? 3 : 2}
            value={input}
            onChange={(e) => setInput(e.target.value)}
            onKeyDown={(e) => {
              if ((e.metaKey || e.ctrlKey) && e.key === 'Enter' && visibleUrls.length > 0) {
                e.preventDefault()
                runQueueUrls()
              } else if (e.key === 'Enter' && !e.shiftKey && visibleUrls.length > 0) {
                e.preventDefault()
                runQueueUrls()
              } else if (e.key === 'Enter' && !e.shiftKey && filteredActions.length > 0 && q) {
                e.preventDefault()
                filteredActions[0].run()
              }
            }}
            placeholder={
              isZh
                ? '例：https://... 1080p 最高优先级 16线程 下完播放\n或直接粘贴包含多个 PDF/视频 链接的杂乱文本批量提取…'
                : 'e.g. https://... 1080p urgent 16 threads play\nOr paste messy text/HTML to batch-extract links…'
            }
            style={{
              width: '100%',
              resize: 'none',
              border: 'none',
              outline: 'none',
              background: 'transparent',
              color: 'var(--text-primary)',
              fontSize: 14,
              lineHeight: 1.5,
              fontFamily: 'inherit',
            }}
          />

          {/* 识别到的智能指令徽章 */}
          {parsed.rawHintSummary.length > 0 && (
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6 }}>
              {parsed.rawHintSummary.map((h) => (
                <span
                  key={h}
                  style={{
                    fontSize: 11,
                    fontWeight: 600,
                    padding: '2px 8px',
                    borderRadius: 999,
                    background: 'rgba(124, 58, 237, 0.14)',
                    color: 'var(--primary)',
                    border: '1px solid rgba(124, 58, 237, 0.25)',
                  }}
                >
                  {h}
                </span>
              ))}
            </div>
          )}
        </div>

        {/* 内容区：批量提取预览 OR 快捷命令 */}
        <div style={{ overflowY: 'auto', padding: 10, flex: 1 }}>
          {parsed.urls.length > 0 && (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
              {parsed.urls.length > 1 && (
                <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6, padding: '0 4px' }}>
                  {CATEGORIES.filter((c) => c.id === 'all' || categoryCounts[c.id] > 0).map(
                    (c) => {
                      const active = category === c.id
                      return (
                        <button
                          key={c.id}
                          type="button"
                          onClick={() => setCategory(c.id)}
                          style={{
                            fontSize: 11,
                            fontWeight: 600,
                            padding: '4px 10px',
                            borderRadius: 999,
                            cursor: 'pointer',
                            border: `1px solid ${active ? 'var(--primary)' : 'var(--border)'}`,
                            background: active ? 'var(--primary)' : 'transparent',
                            color: active ? '#fff' : 'var(--text-secondary)',
                          }}
                        >
                          {isZh ? c.zh : c.en} ({categoryCounts[c.id]})
                        </button>
                      )
                    },
                  )}
                </div>
              )}

              <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                {visibleUrls.slice(0, 12).map((u) => (
                  <div
                    key={u}
                    style={{
                      padding: '8px 10px',
                      borderRadius: 8,
                      border: '1px solid var(--border)',
                      background: 'rgba(255,255,255,0.02)',
                      fontSize: 12,
                      color: 'var(--text-primary)',
                      overflow: 'hidden',
                      textOverflow: 'ellipsis',
                      whiteSpace: 'nowrap',
                    }}
                    title={u}
                  >
                    {u}
                  </div>
                ))}
                {visibleUrls.length > 12 && (
                  <div style={{ fontSize: 12, color: 'var(--text-muted)', padding: '2px 10px' }}>
                    {isZh
                      ? `… 还有 ${visibleUrls.length - 12} 条链接`
                      : `… and ${visibleUrls.length - 12} more link(s)`}
                  </div>
                )}
              </div>
            </div>
          )}

          {filteredActions.length > 0 && (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
              {filteredActions.map((act) => (
                <button
                  key={act.label}
                  type="button"
                  onClick={act.run}
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    width: '100%',
                    padding: '9px 12px',
                    borderRadius: 8,
                    border: 'none',
                    background: 'transparent',
                    color: 'var(--text-primary)',
                    fontSize: 13,
                    cursor: 'pointer',
                    textAlign: 'left',
                  }}
                  onMouseEnter={(e) => {
                    e.currentTarget.style.background = 'var(--surface-hover)'
                  }}
                  onMouseLeave={(e) => {
                    e.currentTarget.style.background = 'transparent'
                  }}
                >
                  <span>{act.label}</span>
                  <span style={{ fontSize: 11, color: 'var(--text-muted)' }}>{act.hint}</span>
                </button>
              ))}
            </div>
          )}
        </div>

        {/* 底部操作栏 */}
        <div
          style={{
            padding: '10px 14px',
            borderTop: '1px solid var(--border)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            fontSize: 12,
            color: 'var(--text-muted)',
          }}
        >
          <span>{toast ?? (isZh ? 'Enter 执行 · Esc 关闭' : 'Enter to run · Esc to close')}</span>
          {visibleUrls.length > 0 && (
            <button
              type="button"
              disabled={busy}
              onClick={runQueueUrls}
              style={{
                padding: '6px 14px',
                borderRadius: 8,
                border: 'none',
                background: 'linear-gradient(135deg, #6366f1, #8b5cf6)',
                color: '#fff',
                fontSize: 12,
                fontWeight: 600,
                cursor: busy ? 'wait' : 'pointer',
              }}
            >
              {busy
                ? isZh
                  ? '添加中…'
                  : 'Queuing…'
                : isZh
                ? `一键加入队列 (${visibleUrls.length})`
                : `Queue ${visibleUrls.length} task(s)`}
            </button>
          )}
        </div>
      </div>
    </div>
  )
}
