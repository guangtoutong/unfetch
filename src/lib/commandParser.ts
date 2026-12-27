export type LinkCategory = 'all' | 'video' | 'archive' | 'document' | 'image' | 'magnet'

export interface ParsedCommand {
  urls: string[]
  priority?: number
  quality?: string
  threads?: number
  playAfter?: boolean
  startAt?: string
  rawHintSummary: string[]
}

const URL_RE = /(?:magnet:\?xt=urn:btih:[a-zA-Z0-9]+[^\s"'<>]*|ed2k:\/\/\|file\|[^\s"'<>]+|(?:https?|ftps?|sftp):\/\/[^\s"'<>)\]]+)/gi

const VIDEO_EXT = /\.(mp4|mkv|webm|mov|avi|flv|m4v|m3u8|mpd|ts)(?:[?#]|$)/i
const ARCHIVE_EXT = /\.(zip|rar|7z|tar|gz|bz2|xz|zst|iso|dmg|img)(?:[?#]|$)/i
const DOC_EXT = /\.(pdf|epub|mobi|docx?|xlsx?|pptx?|csv|txt|md)(?:[?#]|$)/i
const IMAGE_EXT = /\.(png|jpe?g|webp|gif|svg|avif|bmp|tiff?)(?:[?#]|$)/i
const VIDEO_SITE = /(?:youtube\.com|youtu\.be|bilibili\.com|b23\.tv|x\.com|twitter\.com|tiktok\.com|vimeo\.com|twitch\.tv|douyin\.com)/i

export function extractUrls(text: string): string[] {
  const matches = text.match(URL_RE) || []
  const seen = new Set<string>()
  const out: string[] = []
  for (const raw of matches) {
    const cleaned = raw.replace(/[.,;:'"]+$/, '')
    if (cleaned.length < 8) continue
    if (!seen.has(cleaned)) {
      seen.add(cleaned)
      out.push(cleaned)
    }
  }
  return out
}

export function classifyUrl(url: string): LinkCategory {
  if (/^magnet:/i.test(url)) return 'magnet'
  if (VIDEO_EXT.test(url) || VIDEO_SITE.test(url)) return 'video'
  if (ARCHIVE_EXT.test(url)) return 'archive'
  if (DOC_EXT.test(url)) return 'document'
  if (IMAGE_EXT.test(url)) return 'image'
  return 'all'
}

export function filterUrlsByCategory(urls: string[], category: LinkCategory): string[] {
  if (category === 'all') return urls
  return urls.filter((u) => classifyUrl(u) === category)
}

export function parseSmartCommand(input: string, isZh: boolean): ParsedCommand {
  const urls = extractUrls(input)
  const lower = input.toLowerCase()
  const rawHintSummary: string[] = []
  const result: ParsedCommand = { urls, rawHintSummary }

  // Priority
  if (/(最高优先级|紧急|置顶|urgent|top priority|critical)/.test(lower)) {
    result.priority = 2
    rawHintSummary.push(isZh ? '⚡ 紧急置顶' : '⚡ Urgent Priority')
  } else if (/(高优先级|优先|\bhigh\b)/.test(lower)) {
    result.priority = 1
    rawHintSummary.push(isZh ? '↑ 高优先级' : '↑ High Priority')
  } else if (/(低优先级|\blow\b)/.test(lower)) {
    result.priority = -1
    rawHintSummary.push(isZh ? '↓ 低优先级' : '↓ Low Priority')
  }

  // Quality
  if (/(4k|2160p)/.test(lower)) {
    result.quality = '2160p'
    rawHintSummary.push('🎬 4K / 2160p')
  } else if (/1080p/.test(lower)) {
    result.quality = '1080p'
    rawHintSummary.push('🎬 1080p')
  } else if (/720p/.test(lower)) {
    result.quality = '720p'
    rawHintSummary.push('🎬 720p')
  } else if (/480p/.test(lower)) {
    result.quality = '480p'
    rawHintSummary.push('🎬 480p')
  } else if (/(纯音频|只要音频|audio only|\bmp3\b)/.test(lower)) {
    result.quality = 'audio'
    rawHintSummary.push(isZh ? '🎵 纯音频' : '🎵 Audio Only')
  }

  // Threads
  const thMatch = /(\d{1,2})\s*(?:线程|threads?)/i.exec(input)
  if (thMatch) {
    const n = Math.min(32, Math.max(1, parseInt(thMatch[1], 10)))
    result.threads = n
    rawHintSummary.push(isZh ? `🧵 ${n} 线程` : `🧵 ${n} Threads`)
  }

  // Play / stream after
  if (/(边下边播|下完播放|自动播放|\bplay\b|\bstream\b)/.test(lower)) {
    result.playAfter = true
    rawHintSummary.push(isZh ? '▶ 下完播放 / 边下边播' : '▶ Play After / Stream')
  }

  // Relative delay: "2小时后" / "in 2h" / "30分钟后" / "in 30m"
  const relHour = /(\d{1,2})\s*(?:小时后|h\b|hours?)/i.exec(lower)
  const relMin = /(\d{1,3})\s*(?:分钟后|m\b|mins?|minutes?)/i.exec(lower)
  if (relHour) {
    const d = new Date(Date.now() + parseInt(relHour[1], 10) * 3600_000)
    result.startAt = d.toISOString()
    rawHintSummary.push(isZh ? `⏰ ${relHour[1]} 小时后开始` : `⏰ Starts in ${relHour[1]}h`)
  } else if (relMin) {
    const d = new Date(Date.now() + parseInt(relMin[1], 10) * 60_000)
    result.startAt = d.toISOString()
    rawHintSummary.push(isZh ? `⏰ ${relMin[1]} 分钟后开始` : `⏰ Starts in ${relMin[1]}m`)
  }

  return result
}
