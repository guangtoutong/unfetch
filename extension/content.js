// unfetch video hover download pill (Shadow DOM isolated)
(() => {
  if (window.__unfetchHoverInjected) return
  window.__unfetchHoverInjected = true

  const MIN_W = 240
  const MIN_H = 140
  const HIDE_DELAY = 350

  let host = null
  let shadow = null
  let pill = null
  let activeVideo = null
  let hideTimer = null
  let hoverPill = false

  function ensurePill() {
    if (pill) return pill
    host = document.createElement('div')
    host.style.cssText = 'position:fixed;z-index:2147483647;top:0;left:0;pointer-events:none;'
    shadow = host.attachShadow({ mode: 'closed' })

    const style = document.createElement('style')
    style.textContent = `
      .wrap {
        display: flex;
        align-items: center;
        gap: 4px;
        padding: 4px 6px;
        border-radius: 999px;
        background: rgba(18, 16, 36, 0.86);
        border: 1px solid rgba(167, 139, 250, 0.45);
        box-shadow: 0 8px 24px rgba(0, 0, 0, 0.35);
        backdrop-filter: blur(8px);
        font-family: -apple-system, BlinkMacSystemFont, "Inter", system-ui, sans-serif;
        pointer-events: auto;
        opacity: 0;
        transform: translateY(-4px);
        transition: opacity 0.16s ease, transform 0.16s ease;
      }
      .wrap.show {
        opacity: 1;
        transform: translateY(0);
      }
      button {
        border: none;
        border-radius: 999px;
        padding: 4px 10px;
        font-size: 11px;
        font-weight: 600;
        cursor: pointer;
        color: #fff;
        background: linear-gradient(135deg, #6366f1, #8b5cf6);
        transition: filter 0.12s ease;
        white-space: nowrap;
      }
      button.ghost {
        background: rgba(255, 255, 255, 0.12);
        color: #e2e8f0;
      }
      button:hover { filter: brightness(1.12); }
      button.done { background: #10b981; color: #fff; }
    `

    pill = document.createElement('div')
    pill.className = 'wrap'

    const dlBtn = document.createElement('button')
    dlBtn.textContent = '⬇ unfetch'
    dlBtn.title = 'Send video to unfetch'
    dlBtn.addEventListener('click', (e) => {
      e.preventDefault()
      e.stopPropagation()
      sendVideo(dlBtn, false)
    })

    const playBtn = document.createElement('button')
    playBtn.className = 'ghost'
    playBtn.textContent = '▶ Play'
    playBtn.title = 'Download and play in Unflick'
    playBtn.addEventListener('click', (e) => {
      e.preventDefault()
      e.stopPropagation()
      sendVideo(playBtn, true)
    })

    pill.appendChild(dlBtn)
    pill.appendChild(playBtn)

    pill.addEventListener('mouseenter', () => {
      hoverPill = true
      clearTimeout(hideTimer)
    })
    pill.addEventListener('mouseleave', () => {
      hoverPill = false
      scheduleHide()
    })

    shadow.appendChild(style)
    shadow.appendChild(pill)
    document.documentElement.appendChild(host)
    return pill
  }

  function pickTargetUrl(video) {
    const src = video?.currentSrc || video?.src || ''
    if (src && !src.startsWith('blob:') && /^https?:/i.test(src)) {
      return src
    }
    return location.href
  }

  function sendVideo(btn, playAfter) {
    const url = pickTargetUrl(activeVideo)
    const prev = btn.textContent
    btn.textContent = '…'
    try {
      chrome.runtime.sendMessage(
        {
          type: 'download-media',
          url,
          referrer: location.href,
          play_after: playAfter,
        },
        (resp) => {
          if (chrome.runtime.lastError || !resp?.ok) {
            btn.textContent = 'Offline'
          } else {
            btn.textContent = '✓ Sent'
            btn.classList.add('done')
          }
          setTimeout(() => {
            btn.textContent = prev
            btn.classList.remove('done')
          }, 1500)
        },
      )
    } catch {
      btn.textContent = 'Err'
      setTimeout(() => { btn.textContent = prev }, 1500)
    }
  }

  function positionPill(video) {
    if (!video || !host) return
    const rect = video.getBoundingClientRect()
    if (rect.width < MIN_W || rect.height < MIN_H) {
      hideNow()
      return
    }
    const top = Math.max(8, rect.top + 10)
    const right = Math.max(8, window.innerWidth - rect.right + 10)
    host.style.top = `${top}px`
    host.style.left = 'auto'
    host.style.right = `${right}px`
  }

  function showFor(video) {
    clearTimeout(hideTimer)
    activeVideo = video
    ensurePill()
    positionPill(video)
    pill.classList.add('show')
  }

  function hideNow() {
    if (pill) pill.classList.remove('show')
    activeVideo = null
  }

  function scheduleHide() {
    clearTimeout(hideTimer)
    hideTimer = setTimeout(() => {
      if (!hoverPill) hideNow()
    }, HIDE_DELAY)
  }

  document.addEventListener('pointermove', (e) => {
    const el = e.target
    if (el && el.tagName === 'VIDEO') {
      const rect = el.getBoundingClientRect()
      if (rect.width >= MIN_W && rect.height >= MIN_H) {
        showFor(el)
        return
      }
    }
    if (activeVideo) {
      const rect = activeVideo.getBoundingClientRect()
      const inside =
        e.clientX >= rect.left &&
        e.clientX <= rect.right &&
        e.clientY >= rect.top &&
        e.clientY <= rect.bottom
      if (inside) {
        clearTimeout(hideTimer)
        positionPill(activeVideo)
      } else {
        scheduleHide()
      }
    }
  }, { passive: true })

  window.addEventListener('scroll', () => {
    if (activeVideo) positionPill(activeVideo)
  }, { passive: true })
})()
