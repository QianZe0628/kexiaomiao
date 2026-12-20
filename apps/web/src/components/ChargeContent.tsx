import { useCallback, useEffect, useLayoutEffect, useRef, useState, type TouchEvent } from 'react'
import { Modal } from './ui'

const ORIGIN = 'https://charge.qianze.top'

function record(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' ? value as Record<string, unknown> : {}
}

function text(value: unknown): string {
  return typeof value === 'string' ? value.trim() : ''
}

function httpsUrl(value: unknown, image = false): string {
  const input = text(value)
  if (!/^https:\/\//i.test(input) && !(image && /^\/(?!\/)/.test(input))) return ''
  try {
    const url = new URL(input, ORIGIN)
    return url.protocol === 'https:' && !url.username && !url.password ? url.href : ''
  } catch {
    return ''
  }
}

type Announcement = { title: string; image: string; link: string }

export function ChargeAnnouncements({ config }: { config: unknown }) {
  const settings = record(config)
  const notice = record(settings.announcement)
  const carousel = record(settings.carousel)
  const items: Announcement[] = []
  const noticeTitle = text(notice.text)
  if (carousel.enabled === true && Array.isArray(carousel.items)) {
    for (const entry of carousel.items) {
      const item = record(entry)
      const title = text(item.title)
      const image = httpsUrl(item.image, true)
      if (title || image) {
        items.push({ title, image, link: httpsUrl(item.link) })
      }
    }
  }
  if (noticeTitle && !items.some((item) => item.title === noticeTitle)) {
    items.push({ title: noticeTitle, image: '', link: '' })
  }
  const [page, setPage] = useState(1)
  const [offset, setOffset] = useState(0)
  const [moving, setMoving] = useState(false)
  const [touching, setTouching] = useState(false)
  const [open, setOpen] = useState<Announcement | null>(null)
  const [paused, setPaused] = useState(false)
  const viewportRef = useRef<HTMLDivElement>(null)
  const touchStart = useRef<{ x: number; y: number; time: number; horizontal: boolean } | null>(null)
  const lastSwipeAt = useRef(0)
  const count = items.length
  const loop = count > 1
  const selected = loop ? (page + count - 1) % count : 0
  const duration = 320

  const settle = useCallback(() => {
    setMoving(false)
    setPage((current) => current === 0 ? count : current === count + 1 ? 1 : current)
  }, [count])

  const slideTo = useCallback((next: number) => {
    if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) {
      setMoving(false)
      setPage(next === 0 ? count : next === count + 1 ? 1 : next)
    } else {
      setMoving(true)
      setPage(next)
    }
    setOffset(0)
  }, [count])

  useLayoutEffect(() => {
    touchStart.current = null
    setTouching(false)
    setMoving(false)
    setOffset(0)
    setPage((current) => Math.max(1, Math.min(count, current)))
  }, [count])

  useEffect(() => {
    if (!moving) return
    const timer = window.setTimeout(settle, duration + 60)
    return () => window.clearTimeout(timer)
  }, [moving, page, settle])

  useEffect(() => {
    if (!loop || open || paused || touching || moving || window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return
    const delay = Math.max(6500, 8000 - (Date.now() - lastSwipeAt.current))
    const timer = window.setTimeout(() => slideTo(page + 1), delay)
    return () => window.clearTimeout(timer)
  }, [loop, moving, open, page, paused, slideTo, touching])

  function updateTouch(event: TouchEvent<HTMLDivElement>) {
    const start = touchStart.current
    const finger = event.touches[0]
    if (!start || !finger || !viewportRef.current) return
    const dx = finger.clientX - start.x
    const dy = finger.clientY - start.y
    if (!start.horizontal && Math.abs(dx) < Math.abs(dy) + 5) return
    start.horizontal = true
    const width = viewportRef.current.clientWidth
    setOffset(Math.max(-width, Math.min(width, dx)))
  }

  function finishTouch(event?: TouchEvent<HTMLDivElement>) {
    const start = touchStart.current
    const finger = event?.changedTouches[0]
    touchStart.current = null
    setTouching(false)
    if (!start) return
    const dx = finger ? finger.clientX - start.x : 0
    const dy = finger ? finger.clientY - start.y : 0
    const horizontal = start.horizontal || Math.abs(dx) > Math.abs(dy) + 5
    if (!horizontal) return
    lastSwipeAt.current = Date.now()
    const travel = Math.abs(dx)
    const fastFlick = travel >= 28 && travel / Math.max(1, Date.now() - start.time) > .38
    const movedFar = travel >= Math.min(70, (viewportRef.current?.clientWidth || 350) * .2)
    slideTo(finger && (fastFlick || movedFar) ? page + (dx < 0 ? 1 : -1) : page)
  }

  if (!count) return null
  const cardContent = (item: Announcement) => (
    <>
      {item.image ? <img src={item.image} alt="" draggable={false} /> : null}
      <span className="cc-announcement-label">公告</span>
      {item.title ? <strong>{item.title}</strong> : null}
      <span className="cc-announcement-more">全文</span>
    </>
  )
  return (
    <section className="cc-editorial" aria-label="充电公告" onFocus={() => setPaused(true)} onBlur={(event) => {
      if (!event.currentTarget.contains(event.relatedTarget)) setPaused(false)
    }}>
      <div
        ref={viewportRef}
        className="cc-announcement-viewport"
        onTouchStart={(event) => {
          const finger = event.touches[0]
          if (!loop || moving || event.touches.length !== 1 || !finger) return
          touchStart.current = { x: finger.clientX, y: finger.clientY, time: Date.now(), horizontal: false }
          setTouching(true)
        }}
        onTouchMove={updateTouch}
        onTouchEnd={finishTouch}
        onTouchCancel={() => finishTouch()}
      >
        <div
          className="cc-announcement-track"
          style={{
            transform: `translate3d(calc(${loop ? -100 * page : 0}% + ${offset}px), 0, 0)`,
            transitionDuration: moving ? `${duration}ms` : '0ms'
          }}
          onTransitionEnd={(event) => {
            if (event.target === event.currentTarget && event.propertyName === 'transform') settle()
          }}
        >
          {loop ? <div className="card cc-announcement" aria-hidden="true">{cardContent(items[count - 1])}</div> : null}
          {items.map((item, i) => (
            <button key={i} className="card cc-announcement" type="button" aria-hidden={i !== selected} tabIndex={i === selected ? 0 : -1} onClick={(event) => {
              if (i === selected && (event.detail === 0 || (!moving && Date.now() - lastSwipeAt.current > 360))) setOpen(item)
            }}>
              {cardContent(item)}
            </button>
          ))}
          {loop ? <div className="card cc-announcement" aria-hidden="true">{cardContent(items[0])}</div> : null}
        </div>
      </div>
      {count > 1 ? (
        <div className="cc-announcement-pages" role="group" aria-label="选择公告">
          {items.map((item, i) => (
            <button key={i} type="button" aria-label={item.title || `第 ${i + 1} 张公告`} aria-pressed={i === selected} onClick={() => {
              lastSwipeAt.current = Date.now()
              slideTo(i + 1)
            }} />
          ))}
        </div>
      ) : null}
      {open ? (
        <Modal title="充电公告" onClose={() => setOpen(null)}>
          {open.image ? <img className="cc-content-image" src={open.image} alt="公告配图" /> : null}
          {open.title ? <p className="bodycopy cc-content-text">{open.title}</p> : null}
          {open.link ? <a className="softbtn" href={open.link} target="_blank" rel="noopener noreferrer">查看详情</a> : null}
        </Modal>
      ) : null}
    </section>
  )
}

export function ChargeSiteContent({ config, provider }: { config: unknown; provider: string }) {
  const settings = record(config)
  const banner = record(record(settings.siteBannerByProvider)[provider] ?? settings.siteBanner)
  const notice = record(record(settings.chargeNoticeByProvider)[provider] ?? settings.chargeNotice)
  const bannerImage = httpsUrl(banner.url, true)
  const bannerTitle = text(banner.title)
  const rate = text(banner.rate)
  const rates = text(banner.rateDetail).split(/\r?\n/).map((line) => line.trim()).filter(Boolean)
  const noticeImage = httpsUrl(notice.image, true)
  const noticeLines = text(notice.text).split(/\r?\n/).map((line) => line.trim()).filter(Boolean)
  const [zoomedImage, setZoomedImage] = useState<{ url: string; title: string } | null>(null)

  if (!bannerImage && !bannerTitle && !rate && !rates.length && !noticeImage && !noticeLines.length) return null
  return (
    <div className="cc-editorial cc-site-editorial">
      {bannerImage || bannerTitle || rate ? (
        <div className={`card cc-site-banner${bannerImage ? ' is-pictured' : ''}`}>
          {bannerImage ? <img src={bannerImage} alt="" loading="lazy" /> : null}
          <div className="cc-site-banner-caption">
            <strong>{bannerTitle}</strong>
            {rate ? <span>{rate}</span> : null}
          </div>
        </div>
      ) : null}
      {rates.length ? (
        <section className="card cc-content-card">
          <h2>充电资费</h2>
          <ul>{rates.map((line, i) => <li key={i}>{line}</li>)}</ul>
        </section>
      ) : null}
      {noticeLines.length || noticeImage ? (
        <section className="card cc-content-card">
          <h2>{text(notice.title) || '充电须知'}</h2>
          {noticeLines.length ? <ul>{noticeLines.map((line, i) => <li key={i}>{line}</li>)}</ul> : null}
          {noticeImage ? (
            <button className="cc-image-button" type="button" aria-label="放大充电须知配图"
              onClick={() => setZoomedImage({ url: noticeImage, title: text(notice.title) || '充电须知' })}>
              <img className="cc-content-image cc-notice-thumb" src={noticeImage} alt="充电须知配图" loading="lazy" />
            </button>
          ) : null}
        </section>
      ) : null}
      {zoomedImage ? (
        <Modal title={zoomedImage.title} onClose={() => setZoomedImage(null)}>
          <img className="cc-content-image" src={zoomedImage.url} alt="充电须知配图" />
        </Modal>
      ) : null}
    </div>
  )
}
