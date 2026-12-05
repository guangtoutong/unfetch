import React, { useState, useEffect, useRef } from 'react'
import { motion, AnimatePresence } from 'framer-motion'
import { useTranslation } from 'react-i18next'
import { useTaskStore } from '../stores/taskStore'
import { useSettingsStore } from '../stores/settingsStore'
import { detectUrlType } from '../lib/format'
import { api } from '../lib/api'
import { TorrentFilePicker } from './TorrentFilePicker'
import type { AddTaskRequest, TorrentPreview } from '../types'

const qualityKeys = [
  { value: 'best', labelKey: 'quality.best' },
  { value: '1080p', labelKey: 'quality.1080p' },
  { value: '720p', labelKey: 'quality.720p' },
  { value: '480p', labelKey: 'quality.480p' },
  { value: 'audio', labelKey: 'quality.audio' },
]

const UrlTypeIcon: React.FC<{ type: string }> = ({ type }) => {
  if (type === 'bt') {
    return (
      <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="#3b82f6" strokeWidth="2">
        <path d="M12 2L2 7l10 5 10-5-10-5z" />
        <path d="M2 17l10 5 10-5" />
        <path d="M2 12l10 5 10-5" />
      </svg>
    )
  }
  if (type === 'ytdlp') {
    return (
      <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="#ef4444" strokeWidth="2">
        <rect x="2" y="4" width="20" height="16" rx="2" />
        <path d="M9 15V9l7 3-7 3z" fill="#ef4444" stroke="none" />
      </svg>
    )
  }
  return (
    <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="var(--text-muted)" strokeWidth="2">
      <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" />
      <polyline points="7 10 12 15 17 10" />
      <line x1="12" y1="15" x2="12" y2="3" />
    </svg>
  )
}

interface AddTaskDialogProps {
  open: boolean
  onClose: () => void
}

function parseUrls(input: string): string[] {
  return input
    .split(/[\r\n]+/)
    .map((s) => s.trim())
    .filter((s) => s.length > 0)
}

export const AddTaskDialog: React.FC<AddTaskDialogProps> = ({ open, onClose }) => {
  const { addTask } = useTaskStore()
  const { config } = useSettingsStore()
  const { t, i18n } = useTranslation()
  const isZh = (i18n.language || '').toLowerCase().startsWith('zh')

  const [url, setUrl] = useState('')
  const [batchMode, setBatchMode] = useState(false)
  const [urlType, setUrlType] = useState<'http' | 'bt' | 'ytdlp' | 'ftp' | 'ed2k' | 'hls'>('http')
  const [quality, setQuality] = useState('best')
  const [saveDir, setSaveDir] = useState('')
  const [threads, setThreads] = useState(8)
  const [proxy, setProxy] = useState('')
  const [cookies, setCookies] = useState('')
  const [playAfter, setPlayAfter] = useState(false)
  const [showAdvanced, setShowAdvanced] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState('')

  // 新增字段
  const [tags, setTags] = useState<string[]>([])
  const [tagInput, setTagInput] = useState('')
  const [startAt, setStartAt] = useState('') // datetime-local
  const [sha256, setSha256] = useState('')
  const [md5, setMd5] = useState('')
  const [template, setTemplate] = useState('')

  // BT 文件选择
  const [torrentPreview, setTorrentPreview] = useState<TorrentPreview | null>(null)
  const [previewing, setPreviewing] = useState(false)
  // BT 自定义 tracker
  const [customTrackers, setCustomTrackers] = useState('')
  // HTTP 多镜像源
  const [mirrors, setMirrors] = useState('')
  // 任务依赖
  const [dependsOn, setDependsOn] = useState('')

  const urlInputRef = useRef<HTMLInputElement>(null)
  const batchRef = useRef<HTMLTextAreaElement>(null)

  useEffect(() => {
    setSaveDir(config.download_dir || '')
    setThreads(config.http_threads || 8)
    setProxy(config.proxy || '')
    setPlayAfter(config.auto_play_unflick || false)
  }, [config])

  useEffect(() => {
    if (!batchMode) {
      setUrlType(detectUrlType(url))
    }
  }, [url, batchMode])

  useEffect(() => {
    if (open) {
      setTimeout(() => {
        if (batchMode) batchRef.current?.focus()
        else urlInputRef.current?.focus()
      }, 100)
    } else {
      setUrl('')
      setError('')
      setShowAdvanced(false)
      setBatchMode(false)
      setTags([])
      setTagInput('')
      setStartAt('')
      setSha256('')
      setMd5('')
      setTorrentPreview(null)
      setPreviewing(false)
      setCustomTrackers('')
      setMirrors('')
      setDependsOn('')
    }
  }, [open, batchMode])

  useEffect(() => {
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && open) onClose()
    }
    document.addEventListener('keydown', handleKey)
    return () => document.removeEventListener('keydown', handleKey)
  }, [open, onClose])

  const addTagFromInput = () => {
    const t = tagInput.trim().replace(/^#/, '')
    if (!t) return
    if (!tags.includes(t)) {
      setTags([...tags, t])
    }
    setTagInput('')
  }
  const removeTag = (t: string) => setTags(tags.filter((x) => x !== t))

  // start_at: datetime-local → ISO string；空就是立即开始
  const getStartAtISO = (): string | undefined => {
    if (!startAt) return undefined
    const d = new Date(startAt)
    return isNaN(d.getTime()) ? undefined : d.toISOString()
  }

  const buildReq = (u: string, selectedFiles?: number[]): AddTaskRequest => {
    const detectedType = detectUrlType(u)
    const trackerList = customTrackers
      .split(/[\r\n]+/)
      .map((s) => s.trim())
      .filter(Boolean)
    const mirrorList = mirrors
      .split(/[\r\n]+/)
      .map((s) => s.trim())
      .filter(Boolean)
    const depList = dependsOn
      .split(/[\s,;]+/)
      .map((s) => s.trim())
      .filter(Boolean)
    return {
      url: u,
      save_dir: saveDir || undefined,
      threads: detectedType === 'http' || detectedType === 'hls' ? threads : undefined,
      proxy: proxy || undefined,
      cookies: cookies || undefined,
      quality: detectedType === 'ytdlp' || detectedType === 'hls' ? quality : undefined,
      play_after: playAfter,
      tags: tags.length > 0 ? tags : undefined,
      start_at: getStartAtISO(),
      expected_sha256: sha256 || undefined,
      expected_md5: md5 || undefined,
      selected_files: selectedFiles,
      custom_trackers: detectedType === 'bt' && trackerList.length > 0 ? trackerList : undefined,
      mirrors: detectedType === 'http' && mirrorList.length > 0 ? mirrorList : undefined,
      depends_on: depList.length > 0 ? depList : undefined,
      template: template || undefined,
    }
  }

  const handleSubmit = async () => {
    const urls = batchMode ? parseUrls(url) : (url.trim() ? [url.trim()] : [])
    if (urls.length === 0) {
      setError(batchMode ? t('addTask.errorEmptyBatch') : t('addTask.errorEmpty'))
      return
    }

    setError('')

    // 单 URL + BT 类型：先调 preview API，进入文件选择界面
    if (!batchMode && urls.length === 1 && urlType === 'bt') {
      const u = urls[0]
      setPreviewing(true)
      try {
        const preview = await api.previewTorrent(u)
        setTorrentPreview(preview)
      } catch (e) {
        setError((e as Error).message || '获取种子元信息失败')
      } finally {
        setPreviewing(false)
      }
      return
    }

    setSubmitting(true)
    try {
      let succeeded = 0
      for (const u of urls) {
        try {
          await addTask(buildReq(u))
          succeeded++
        } catch (e) {
          console.error('add task failed', u, e)
        }
      }
      if (succeeded === 0) {
        setError(t('addTask.errorFail'))
      } else {
        onClose()
      }
    } catch (err) {
      setError((err as Error).message || t('addTask.errorFail'))
    } finally {
      setSubmitting(false)
    }
  }

  // 从 TorrentFilePicker 拿到选定文件后真正下单
  const handleTorrentConfirm = async (selectedIndices: number[]) => {
    if (!torrentPreview) return
    setSubmitting(true)
    setError('')
    try {
      await addTask(buildReq(url.trim(), selectedIndices))
      onClose()
    } catch (err) {
      setError((err as Error).message || t('addTask.errorFail'))
    } finally {
      setSubmitting(false)
    }
  }

  const handleSelectDir = async () => {
    try {
      const { invoke } = await import('@tauri-apps/api/core')
      const dir = await invoke<string>('select_directory')
      if (dir) setSaveDir(dir)
    } catch {}
  }

  const urlTypeLabels: Record<string, string> = {
    http: t('urlType.http'),
    bt: t('urlType.bt'),
    ytdlp: t('urlType.ytdlp'),
    ftp: 'FTP / SFTP',
    ed2k: 'eD2k',
    hls: 'HLS (.m3u8)',
  }

  // 批量解析预览
  const parsedBatch = batchMode ? parseUrls(url) : []

  // Mac App Store 版（masbuild）只支持 HTTP/HTTPS 与 FTP/SFTP 直链。检测到 BT/磁力/ed2k/视频站
  // URL 时给出引导到官网完整版的提示并禁止提交（后端也会以 403 兜底）。
  const isAppStore = __APP_STORE_BUILD__
  const blockedByAppStore = isAppStore && !batchMode && url.trim().length > 0 && urlType !== 'http' && urlType !== 'ftp'

  return (
    <AnimatePresence>
      {open && (
        <>
          <motion.div
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.18 }}
            onClick={onClose}
            style={{
              position: 'fixed',
              inset: 0,
              background: 'rgba(0,0,0,0.7)',
              backdropFilter: 'blur(6px)',
              WebkitBackdropFilter: 'blur(6px)',
              zIndex: 100,
            }}
          />

          <div
            style={{
              position: 'fixed',
              inset: 0,
              zIndex: 101,
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              padding: 16,
              pointerEvents: 'none',
            }}
          >
            <motion.div
              initial={{ opacity: 0, scale: 0.94, y: -10 }}
              animate={{ opacity: 1, scale: 1, y: 0 }}
              exit={{ opacity: 0, scale: 0.94, y: -10 }}
              transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
              style={{
                pointerEvents: 'auto',
                width: 560,
                maxWidth: '100%',
                maxHeight: '100%',
                background: 'var(--bg-elevated)',
                border: '1px solid var(--border-strong)',
                borderRadius: 16,
                boxShadow: '0 25px 60px rgba(0,0,0,0.6), 0 0 0 1px rgba(99,102,241,0.1)',
                overflow: 'hidden',
                display: 'flex',
                flexDirection: 'column',
              }}
            >
            <div style={{ height: 2, background: 'linear-gradient(90deg, #6366f1, #8b5cf6, #ec4899)', flexShrink: 0 }} />

            <div style={{ padding: '20px 24px 24px', overflow: 'auto', flex: 1 }}>
              {/* BT 文件选择步骤（preview 拿到后切换到此视图） */}
              {torrentPreview ? (
                <>
                  <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 16 }}>
                    <div style={{ fontSize: 15, fontWeight: 700, color: 'var(--text-primary)' }}>{isZh ? '选择要下载的文件' : 'Select files to download'}</div>
                    <button
                      onClick={() => setTorrentPreview(null)}
                      style={{ fontSize: 12, padding: '5px 10px', background: 'transparent', border: '1px solid var(--border)', borderRadius: 6, color: 'var(--text-secondary)', cursor: 'pointer' }}
                    >
                      {isZh ? '← 返回修改' : '← Back'}
                    </button>
                  </div>
                  <TorrentFilePicker
                    preview={torrentPreview}
                    submitting={submitting}
                    onCancel={() => setTorrentPreview(null)}
                    onConfirm={handleTorrentConfirm}
                  />
                  {error && (
                    <div style={{ marginTop: 12, padding: '9px 12px', background: 'rgba(239,68,68,0.1)', border: '1px solid rgba(239,68,68,0.25)', borderRadius: 8, color: '#ef4444', fontSize: 12 }}>
                      {error}
                    </div>
                  )}
                </>
              ) : (<>
              {/* 标题 + 模式切换 */}
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 20 }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
                  <div style={{ width: 32, height: 32, borderRadius: 8, background: 'rgba(99,102,241,0.12)', border: '1px solid var(--border)', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                    <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="var(--primary)" strokeWidth="2">
                      <line x1="12" y1="5" x2="12" y2="19" />
                      <line x1="5" y1="12" x2="19" y2="12" />
                    </svg>
                  </div>
                  <div>
                    <div style={{ fontSize: 15, fontWeight: 700, color: 'var(--text-primary)' }}>{t('addTask.title')}</div>
                    <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>
                      {isAppStore
                        ? (isZh ? '多线程 HTTP / HTTPS 与 FTP 直链下载' : 'Multi-threaded HTTP / HTTPS & FTP downloads')
                        : t('addTask.subtitle')}
                    </div>
                  </div>
                </div>

                <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                  {/* 批量开关 */}
                  <button
                    onClick={() => { setBatchMode(!batchMode); setUrl('') }}
                    title={t('addTask.batchToggle')}
                    style={{
                      height: 28,
                      padding: '0 10px',
                      borderRadius: 6,
                      border: `1px solid ${batchMode ? 'var(--primary)' : 'var(--border)'}`,
                      background: batchMode ? 'rgba(99,102,241,0.12)' : 'rgba(255,255,255,0.04)',
                      color: batchMode ? 'var(--primary)' : 'var(--text-secondary)',
                      cursor: 'pointer',
                      fontSize: 12,
                      fontWeight: 600,
                      display: 'flex',
                      alignItems: 'center',
                      gap: 4,
                    }}
                  >
                    <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                      <line x1="8" y1="6" x2="21" y2="6" />
                      <line x1="8" y1="12" x2="21" y2="12" />
                      <line x1="8" y1="18" x2="21" y2="18" />
                      <line x1="3" y1="6" x2="3.01" y2="6" />
                      <line x1="3" y1="12" x2="3.01" y2="12" />
                      <line x1="3" y1="18" x2="3.01" y2="18" />
                    </svg>
                    {t('addTask.batchToggle')}
                  </button>

                  <button onClick={onClose} style={{ width: 28, height: 28, display: 'flex', alignItems: 'center', justifyContent: 'center', background: 'rgba(255,255,255,0.05)', border: '1px solid var(--border)', borderRadius: 6, cursor: 'pointer', color: 'var(--text-muted)' }}>
                    <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5">
                      <line x1="18" y1="6" x2="6" y2="18" />
                      <line x1="6" y1="6" x2="18" y2="18" />
                    </svg>
                  </button>
                </div>
              </div>

              {/* URL 输入 */}
              <div style={{ marginBottom: 14 }}>
                <label style={{ display: 'block', fontSize: 12, fontWeight: 600, color: 'var(--text-secondary)', marginBottom: 6 }}>
                  {batchMode ? t('addTask.urlBatch') : t('addTask.url')}
                </label>
                {batchMode ? (
                  <textarea
                    ref={batchRef}
                    placeholder={isAppStore ? 'https://example.com/file1.zip\nhttps://example.com/file2.zip' : t('addTask.urlBatchPlaceholder')}
                    value={url}
                    onChange={(e) => setUrl(e.target.value)}
                    className="input-base"
                    style={{ minHeight: 100, fontFamily: 'monospace', fontSize: 12, resize: 'vertical' }}
                  />
                ) : (
                  <div style={{ position: 'relative' }}>
                    <span style={{ position: 'absolute', left: 11, top: '50%', transform: 'translateY(-50%)', display: 'flex', alignItems: 'center', zIndex: 1 }}>
                      <UrlTypeIcon type={urlType} />
                    </span>
                    <input
                      ref={urlInputRef}
                      type="text"
                      placeholder={isAppStore ? 'https://example.com/file.zip' : t('addTask.urlPlaceholder')}
                      value={url}
                      onChange={(e) => setUrl(e.target.value)}
                      onKeyDown={(e) => e.key === 'Enter' && handleSubmit()}
                      className="input-base"
                      style={{ paddingLeft: 36 }}
                    />
                  </div>
                )}
                {url && !batchMode && !blockedByAppStore && (
                  <div style={{ marginTop: 5, fontSize: 11, color: 'var(--text-muted)' }}>
                    {t('addTask.detectedType')}<span style={{ color: 'var(--primary)', fontWeight: 600 }}>{urlTypeLabels[urlType]}</span>
                  </div>
                )}
                {blockedByAppStore && (
                  <div style={{ marginTop: 8, padding: '10px 12px', background: 'rgba(168,85,247,0.1)', border: '1px solid rgba(168,85,247,0.3)', borderRadius: 8, fontSize: 12, color: 'var(--text-secondary)', lineHeight: 1.5 }}>
                    {isZh
                      ? '当前版本仅支持 HTTP / HTTPS 与 FTP / SFTP 直链文件下载。'
                      : 'This edition supports direct HTTP / HTTPS and FTP / SFTP file downloads only.'}
                  </div>
                )}
                {batchMode && parsedBatch.length > 0 && (
                  <div style={{ marginTop: 5, fontSize: 11, color: 'var(--text-muted)' }}>
                    {t('addTask.willCreate', { count: parsedBatch.length })}
                  </div>
                )}
              </div>

              {/* 质量（ytdlp / hls 单 URL 模式显示；App Store 版无视频下载，隐藏） */}
              {(urlType === 'ytdlp' || urlType === 'hls') && !batchMode && !isAppStore && (
                <div style={{ marginBottom: 14 }}>
                  <label style={{ display: 'block', fontSize: 12, fontWeight: 600, color: 'var(--text-secondary)', marginBottom: 6 }}>
                    {t('addTask.quality')}
                  </label>
                  <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                    {qualityKeys.map((opt) => (
                      <button
                        key={opt.value}
                        onClick={() => setQuality(opt.value)}
                        style={{
                          padding: '6px 12px',
                          borderRadius: 7,
                          border: `1px solid ${quality === opt.value ? 'var(--primary)' : 'var(--border)'}`,
                          background: quality === opt.value ? 'rgba(99,102,241,0.15)' : 'rgba(255,255,255,0.03)',
                          color: quality === opt.value ? 'var(--primary)' : 'var(--text-secondary)',
                          cursor: 'pointer',
                          fontSize: 12,
                          fontWeight: quality === opt.value ? 600 : 400,
                        }}
                      >
                        {t(opt.labelKey)}
                      </button>
                    ))}
                  </div>
                </div>
              )}

              {/* HTTP / HLS 线程数 */}
              {(urlType === 'http' || urlType === 'hls') && !batchMode && (
                <div style={{ marginBottom: 14 }}>
                  <label style={{ display: 'block', fontSize: 12, fontWeight: 600, color: 'var(--text-secondary)', marginBottom: 6 }}>
                    {t('addTask.threads', { count: threads })}
                  </label>
                  <input type="range" min={1} max={32} value={threads} onChange={(e) => setThreads(Number(e.target.value))} />
                </div>
              )}

              {/* 保存目录 */}
              <div style={{ marginBottom: 14 }}>
                <label style={{ display: 'block', fontSize: 12, fontWeight: 600, color: 'var(--text-secondary)', marginBottom: 6 }}>
                  {t('addTask.saveDir')}
                </label>
                <div style={{ display: 'flex', gap: 8 }}>
                  <div style={{ flex: 1, position: 'relative' }}>
                    <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="var(--text-muted)" strokeWidth="2" style={{ position: 'absolute', left: 10, top: '50%', transform: 'translateY(-50%)' }}>
                      <path d="M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z" />
                    </svg>
                    <input type="text" placeholder={config.download_dir || t('addTask.saveDirPlaceholder')} value={saveDir} onChange={(e) => setSaveDir(e.target.value)} className="input-base" style={{ paddingLeft: 30 }} />
                  </div>
                  <button onClick={handleSelectDir} className="btn btn-ghost" style={{ flexShrink: 0, height: 38 }}>{t('addTask.browse')}</button>
                </div>
              </div>

              {/* 标签 */}
              <div style={{ marginBottom: 14 }}>
                <label style={{ display: 'block', fontSize: 12, fontWeight: 600, color: 'var(--text-secondary)', marginBottom: 6 }}>
                  {t('addTask.tags')}
                </label>
                <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6, marginBottom: 6 }}>
                  {tags.map((t) => (
                    <span key={t} style={{ display: 'inline-flex', alignItems: 'center', gap: 4, padding: '3px 8px', background: 'rgba(168,85,247,0.12)', color: '#a855f7', borderRadius: 5, fontSize: 11, fontWeight: 600 }}>
                      #{t}
                      <button onClick={() => removeTag(t)} style={{ width: 12, height: 12, border: 'none', background: 'none', color: 'currentColor', cursor: 'pointer', padding: 0, display: 'flex', alignItems: 'center', justifyContent: 'center', opacity: 0.7 }}>
                        ×
                      </button>
                    </span>
                  ))}
                </div>
                <input
                  type="text"
                  placeholder={t('addTask.tagsPlaceholder')}
                  value={tagInput}
                  onChange={(e) => setTagInput(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ',') {
                      e.preventDefault()
                      addTagFromInput()
                    }
                  }}
                  className="input-base"
                />
              </div>

              {/* 高级选项 */}
              <div style={{ marginBottom: 16 }}>
                <button
                  onClick={() => setShowAdvanced(!showAdvanced)}
                  style={{ display: 'flex', alignItems: 'center', gap: 6, background: 'none', border: 'none', cursor: 'pointer', color: 'var(--text-muted)', fontSize: 12, padding: 0 }}
                >
                  <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" style={{ transform: showAdvanced ? 'rotate(90deg)' : 'rotate(0)', transition: 'transform 0.2s' }}>
                    <polyline points="9 18 15 12 9 6" />
                  </svg>
                  {t('addTask.advanced')}
                </button>

                <AnimatePresence>
                  {showAdvanced && (
                    <motion.div
                      initial={{ height: 0, opacity: 0 }}
                      animate={{ height: 'auto', opacity: 1 }}
                      exit={{ height: 0, opacity: 0 }}
                      transition={{ duration: 0.2 }}
                      style={{ overflow: 'hidden' }}
                    >
                      <div style={{ paddingTop: 12, display: 'flex', flexDirection: 'column', gap: 12 }}>
                        {/* 任务模板 */}
                        {(config.task_templates ?? []).length > 0 && (
                          <div>
                            <label style={{ display: 'block', fontSize: 12, fontWeight: 600, color: 'var(--text-secondary)', marginBottom: 5 }}>
                              {t('addTask.template')}
                            </label>
                            <select
                              value={template}
                              onChange={(e) => setTemplate(e.target.value)}
                              className="input-base"
                              style={{ height: 38 }}
                            >
                              <option value="">{t('addTask.templateNone')}</option>
                              {(config.task_templates ?? []).map((tpl) => (
                                <option key={tpl.name} value={tpl.name}>{tpl.name}</option>
                              ))}
                            </select>
                          </div>
                        )}

                        {/* 代理 */}
                        <div>
                          <label style={{ display: 'block', fontSize: 12, fontWeight: 600, color: 'var(--text-secondary)', marginBottom: 5 }}>{t('addTask.proxy')}</label>
                          <input type="text" placeholder={t('addTask.proxyPlaceholder')} value={proxy} onChange={(e) => setProxy(e.target.value)} className="input-base" />
                        </div>

                        {/* BT 自定义 tracker（App Store 版无 BT，隐藏） */}
                        {urlType === 'bt' && !isAppStore && (
                          <div>
                            <label style={{ display: 'block', fontSize: 12, fontWeight: 600, color: 'var(--text-secondary)', marginBottom: 5 }}>
                              {t('addTask.customTrackers')}
                            </label>
                            <textarea
                              placeholder={'udp://my-private.tracker:6969/announce\nhttp://example.com:8080/announce'}
                              value={customTrackers}
                              onChange={(e) => setCustomTrackers(e.target.value)}
                              className="input-base"
                              style={{ minHeight: 60, fontFamily: 'monospace', fontSize: 11, resize: 'vertical' }}
                            />
                            <div style={{ fontSize: 10, color: 'var(--text-muted)', marginTop: 3 }}>
                              {t('addTask.customTrackersHint')}
                            </div>
                          </div>
                        )}

                        {/* HTTP 多镜像源 */}
                        {urlType === 'http' && (
                          <div>
                            <label style={{ display: 'block', fontSize: 12, fontWeight: 600, color: 'var(--text-secondary)', marginBottom: 5 }}>
                              {t('addTask.mirrors')}
                            </label>
                            <textarea
                              placeholder={'https://mirror1.example.com/file.iso\nhttps://mirror2.example.com/file.iso'}
                              value={mirrors}
                              onChange={(e) => setMirrors(e.target.value)}
                              className="input-base"
                              style={{ minHeight: 60, fontFamily: 'monospace', fontSize: 11, resize: 'vertical' }}
                            />
                            <div style={{ fontSize: 10, color: 'var(--text-muted)', marginTop: 3 }}>
                              {t('addTask.mirrorsHint')}
                            </div>
                          </div>
                        )}

                        {/* 任务依赖 */}
                        <div>
                          <label style={{ display: 'block', fontSize: 12, fontWeight: 600, color: 'var(--text-secondary)', marginBottom: 5 }}>
                            {t('addTask.dependsOn')}
                          </label>
                          <input
                            type="text"
                            value={dependsOn}
                            onChange={(e) => setDependsOn(e.target.value)}
                            placeholder="task-id-1, task-id-2"
                            className="input-base"
                            style={{ fontFamily: 'monospace', fontSize: 11 }}
                          />
                          <div style={{ fontSize: 10, color: 'var(--text-muted)', marginTop: 3 }}>
                            {t('addTask.dependsOnHint')}
                          </div>
                        </div>

                        {/* 定时下载 */}
                        <div>
                          <label style={{ display: 'block', fontSize: 12, fontWeight: 600, color: 'var(--text-secondary)', marginBottom: 5 }}>
                            {t('addTask.startAt')}
                          </label>
                          <div style={{ display: 'flex', gap: 6, alignItems: 'center' }}>
                            <input type="datetime-local" value={startAt} onChange={(e) => setStartAt(e.target.value)} className="input-base" style={{ flex: 1 }} />
                            {startAt && (
                              <button onClick={() => setStartAt('')} style={{ height: 38, padding: '0 10px', border: '1px solid var(--border)', borderRadius: 7, background: 'rgba(255,255,255,0.04)', color: 'var(--text-muted)', fontSize: 11, cursor: 'pointer' }}>{t('addTask.clear')}</button>
                            )}
                          </div>
                        </div>

                        {/* 哈希校验 */}
                        <div>
                          <label style={{ display: 'block', fontSize: 12, fontWeight: 600, color: 'var(--text-secondary)', marginBottom: 5 }}>
                            {t('addTask.checksum')}
                          </label>
                          <input type="text" placeholder={t('addTask.sha256Placeholder')} value={sha256} onChange={(e) => setSha256(e.target.value)} className="input-base" style={{ marginBottom: 6, fontFamily: 'monospace', fontSize: 11 }} />
                          <input type="text" placeholder={t('addTask.md5Placeholder')} value={md5} onChange={(e) => setMd5(e.target.value)} className="input-base" style={{ fontFamily: 'monospace', fontSize: 11 }} />
                        </div>

                        {/* Cookie（App Store 版无视频下载，隐藏） */}
                        {urlType === 'ytdlp' && !isAppStore && (
                          <div>
                            <label style={{ display: 'block', fontSize: 12, fontWeight: 600, color: 'var(--text-secondary)', marginBottom: 5 }}>{t('addTask.cookies')}</label>
                            <textarea placeholder={t('addTask.cookiesPlaceholder')} value={cookies} onChange={(e) => setCookies(e.target.value)} className="input-base" style={{ height: 72, resize: 'vertical', fontFamily: 'monospace', fontSize: 11 }} />
                          </div>
                        )}

                        {/* 下载完成后播放（App Store 版隐藏） */}
                        {!isAppStore && (
                          <label style={{ display: 'flex', alignItems: 'center', gap: 10, cursor: 'pointer' }}>
                            <div onClick={() => setPlayAfter(!playAfter)} style={{ width: 36, height: 20, borderRadius: 10, background: playAfter ? 'var(--primary)' : 'rgba(255,255,255,0.1)', position: 'relative', cursor: 'pointer', transition: 'background 0.2s', border: '1px solid var(--border)' }}>
                              <div style={{ position: 'absolute', top: 2, left: playAfter ? 17 : 2, width: 14, height: 14, borderRadius: '50%', background: 'white', transition: 'left 0.2s', boxShadow: '0 1px 3px rgba(0,0,0,0.3)' }} />
                            </div>
                            <span style={{ fontSize: 12, color: 'var(--text-secondary)' }}>{t('addTask.playAfter')}</span>
                          </label>
                        )}
                      </div>
                    </motion.div>
                  )}
                </AnimatePresence>
              </div>

              {error && (
                <div style={{ padding: '9px 12px', background: 'rgba(239,68,68,0.1)', border: '1px solid rgba(239,68,68,0.25)', borderRadius: 8, color: '#ef4444', fontSize: 12, marginBottom: 14, display: 'flex', alignItems: 'center', gap: 7 }}>
                  <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                    <circle cx="12" cy="12" r="10" />
                    <line x1="12" y1="8" x2="12" y2="12" />
                    <line x1="12" y1="16" x2="12.01" y2="16" />
                  </svg>
                  {error}
                </div>
              )}

              <div style={{ display: 'flex', gap: 8, justifyContent: 'flex-end' }}>
                <button className="btn btn-ghost" onClick={onClose}>{t('addTask.cancel')}</button>
                <button
                  className="btn btn-primary"
                  onClick={handleSubmit}
                  disabled={submitting || previewing || !url.trim() || blockedByAppStore}
                  style={{ minWidth: 100, position: 'relative', boxShadow: '0 0 16px rgba(99,102,241,0.35)' }}
                >
                  {previewing ? (
                    <span style={{ display: 'flex', alignItems: 'center', gap: 7 }}>
                      <span style={{ width: 12, height: 12, borderRadius: '50%', border: '1.5px solid rgba(255,255,255,0.3)', borderTopColor: 'white', animation: 'spin 0.7s linear infinite' }} />
                      {isZh ? '正在解析种子...' : 'Parsing torrent...'}
                    </span>
                  ) : submitting ? (
                    <span style={{ display: 'flex', alignItems: 'center', gap: 7 }}>
                      <span style={{ width: 12, height: 12, borderRadius: '50%', border: '1.5px solid rgba(255,255,255,0.3)', borderTopColor: 'white', animation: 'spin 0.7s linear infinite' }} />
                      {t('addTask.submitting')}
                    </span>
                  ) : (
                    <>
                      <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5">
                        <polyline points="8 17 12 21 16 17" />
                        <line x1="12" y1="12" x2="12" y2="21" />
                        <path d="M20.88 18.09A5 5 0 0 0 18 9h-1.26A8 8 0 1 0 3 16.29" />
                      </svg>
                      {batchMode && parsedBatch.length > 1 ? t('addTask.submitBatch', { count: parsedBatch.length }) : t('addTask.submit')}
                    </>
                  )}
                </button>
              </div>
              </>)}
            </div>
            </motion.div>
          </div>
        </>
      )}
    </AnimatePresence>
  )
}
