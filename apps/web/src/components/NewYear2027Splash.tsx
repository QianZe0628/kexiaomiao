import { useCallback, useEffect, useRef, useState, type CSSProperties, type PointerEvent } from 'react'
import { createPortal } from 'react-dom'
import { haptic } from '../haptics'
import './newyear-2027-splash.css'

type ShellType = 'willow' | 'pistil' | 'heart' | 'star' | 'chrysanthemum'

type Palette = {
  core: string
  mid: string
  glow: [number, number, number]
}

const PALETTES: Palette[] = [
  { core: '#fffef5', mid: '#ffe08a', glow: [255, 214, 118] }, // 0 鎏金香槟
  { core: '#fff6f5', mid: '#ff7b7b', glow: [255, 108, 108] }, // 1 盛世绯红
  { core: '#ffffff', mid: '#8ecbff', glow: [130, 198, 255] }, // 2 冰雾琉璃蓝
  { core: '#fff7fb', mid: '#ff99cc', glow: [255, 146, 204] }, // 3 桃花粉金
  { core: '#faf5ff', mid: '#c49bff', glow: [190, 142, 255] }, // 4 星云紫晶
  { core: '#f4fff8', mid: '#7cf0b2', glow: [110, 236, 170] }  // 5 翡翠青金
]

type CharacterSpec = {
  id: 'man' | 'lan' | 'xi' | 'mei' | 'fei' | 'wolf'
  name: string
  shout: string
  tier: 'is-back' | 'is-mid' | 'is-center'
  delayMs: number
  bounceSec: number
  tiltDeg: number
  shell: ShellType
  palIdx: number
}

const SQUAD: CharacterSpec[] = [
  { id: 'man',  name: '慢羊羊', shout: '稳过!',     tier: 'is-back',   delayMs: 340, bounceSec: 1.58, tiltDeg: -2.5, shell: 'willow', palIdx: 5 },
  { id: 'lan',  name: '懒羊羊', shout: '开饭啦!',   tier: 'is-mid',    delayMs: 180, bounceSec: 1.22, tiltDeg:  3.5, shell: 'star',   palIdx: 0 },
  { id: 'xi',   name: '喜羊羊', shout: '2027冲呀!', tier: 'is-center', delayMs:  30, bounceSec: 1.08, tiltDeg: -4.0, shell: 'pistil', palIdx: 2 },
  { id: 'mei',  name: '美羊羊', shout: '新年美美!', tier: 'is-mid',    delayMs: 120, bounceSec: 1.25, tiltDeg:  3.0, shell: 'heart',  palIdx: 3 },
  { id: 'fei',  name: '沸羊羊', shout: '加油干!',   tier: 'is-back',   delayMs: 260, bounceSec: 1.18, tiltDeg: -3.0, shell: 'willow', palIdx: 1 },
  { id: 'wolf', name: '灰太狼', shout: '新年别跑!', tier: 'is-back',   delayMs: 420, bounceSec: 1.42, tiltDeg:  4.0, shell: 'pistil', palIdx: 4 }
]

function spriteUrl(id: CharacterSpec['id']): string {
  const base = (import.meta.env.BASE_URL || './').replace(/\/?$/, '/')
  return `${base}newyear2027/${id}.webp`
}

export type NewYear2027SplashProps = {
  /** 手动预览模式时停留更久，方便互动点击 */
  previewMode?: boolean
  onFinish: () => void
}

export default function NewYear2027Splash({ previewMode = false, onFinish }: NewYear2027SplashProps) {
  const durationSec = previewMode ? 10 : 6
  const [fading, setFading] = useState(false)
  const [secondsLeft, setSecondsLeft] = useState(durationSec)
  const [squadEntered, setSquadEntered] = useState(false)
  const [leapingId, setLeapingId] = useState<string | null>(null)
  const [reducedMotion, setReducedMotion] = useState(false)

  const canvasRef = useRef<HTMLCanvasElement | null>(null)
  const squadRef = useRef<HTMLDivElement | null>(null)
  const closingRef = useRef(false)
  const launchRef = useRef<((x: number, y: number, shell?: ShellType, palIdx?: number) => void) | null>(null)
  const onFinishRef = useRef(onFinish)
  onFinishRef.current = onFinish

  const dismiss = useCallback(() => {
    if (closingRef.current) return
    closingRef.current = true
    setFading(true)
    window.setTimeout(() => {
      onFinishRef.current()
    }, 640)
  }, [])

  useEffect(() => {
    const mq = typeof window !== 'undefined' && window.matchMedia
      ? window.matchMedia('(prefers-reduced-motion: reduce)')
      : null
    const isReduced = Boolean(mq?.matches)
    setReducedMotion(isReduced)

    let left = durationSec
    setSecondsLeft(left)
    const countInterval = window.setInterval(() => {
      left -= 1
      if (left > 0) setSecondsLeft(left)
    }, 1000)
    const closeTimeout = window.setTimeout(dismiss, durationSec * 1000)

    if (isReduced) {
      setSquadEntered(true)
      return () => {
        window.clearInterval(countInterval)
        window.clearTimeout(closeTimeout)
      }
    }

    const canvas = canvasRef.current
    const ctx = canvas?.getContext('2d', { alpha: true })
    if (!canvas || !ctx) {
      return () => {
        window.clearInterval(countInterval)
        window.clearTimeout(closeTimeout)
      }
    }

    let W = window.innerWidth
    let H = window.innerHeight
    let dpr = Math.min(window.devicePixelRatio || 1, 2)
    let rafId = 0
    let disposed = false
    const timers: number[] = []

    type Star = { x: number; y: number; r: number; a: number; phase: number; speed: number }
    type Rocket = {
      x: number; y: number; vx: number; vy: number; g: number
      targetY: number; life: number; maxLife: number
      trail: Array<{ x: number; y: number }>
      pal: Palette; shellType: ShellType
    }
    type Particle = {
      x: number; y: number; vx: number; vy: number
      drag: number; gravity: number; alpha: number; decay: number
      size: number; pal: Palette
      trail: Array<{ x: number; y: number }>; maxTrail: number
      glitter: boolean; glitterPhase: number
    }
    type TextParticle = {
      x: number; y: number; tx: number; ty: number
      vx: number; vy: number; size: number; pal: Palette
      twinkle: number; dropTimer: number
    }
    type Flash = { x: number; y: number; r: number; alpha: number; decay: number; rgb: [number, number, number] }

    const stars: Star[] = []
    const rockets: Rocket[] = []
    const particles: Particle[] = []
    const textParticles: TextParticle[] = []
    const flashes: Flash[] = []

    const initStars = () => {
      stars.length = 0
      const count = Math.min(82, Math.floor((W * H) / 4400))
      for (let i = 0; i < count; i++) {
        stars.push({
          x: Math.random() * W,
          y: Math.random() * H * 0.72,
          r: 0.45 + Math.random() * 1.2,
          a: 0.2 + Math.random() * 0.55,
          phase: Math.random() * Math.PI * 2,
          speed: 0.7 + Math.random() * 1.4
        })
      }
    }

    const resize = () => {
      dpr = Math.min(window.devicePixelRatio || 1, 2)
      W = Math.max(1, window.innerWidth)
      H = Math.max(1, window.innerHeight)
      canvas.width = Math.floor(W * dpr)
      canvas.height = Math.floor(H * dpr)
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
      initStars()
    }
    resize()
    window.addEventListener('resize', resize)

    const pickShell = (): ShellType => {
      const r = Math.random()
      if (r < 0.30) return 'willow'
      if (r < 0.58) return 'pistil'
      if (r < 0.76) return 'heart'
      if (r < 0.90) return 'star'
      return 'chrysanthemum'
    }

    const burst = (x: number, y: number, shellType: ShellType, pal: Palette) => {
      flashes.push({
        x, y,
        r: Math.min(W, H) * (shellType === 'willow' ? 0.62 : 0.48),
        alpha: 0.30,
        decay: 0.013,
        rgb: pal.glow
      })

      if (particles.length > 740) {
        particles.splice(0, particles.length - 520)
      }
      const scale = Math.min(1.22, Math.max(0.82, W / 380))

      if (shellType === 'heart') {
        const count = 62
        for (let i = 0; i < count; i++) {
          const t = (Math.PI * 2 * i) / count
          const hx = 16 * Math.pow(Math.sin(t), 3)
          const hy = -(13 * Math.cos(t) - 5 * Math.cos(2 * t) - 2 * Math.cos(3 * t) - Math.cos(4 * t))
          particles.push({
            x, y,
            vx: hx * 0.21 * scale,
            vy: hy * 0.21 * scale,
            drag: 0.96, gravity: 0.032, alpha: 1,
            decay: 0.011 + Math.random() * 0.004,
            size: 1.9, pal: PALETTES[3],
            trail: [], maxTrail: 9,
            glitter: true, glitterPhase: i
          })
        }
        return
      }

      if (shellType === 'star') {
        const spikes = 5
        const pts = 68
        for (let i = 0; i < pts; i++) {
          const frac = i / pts
          const a = frac * Math.PI * 2 - Math.PI / 2
          const seg = (frac * spikes * 2) % 2
          const radius = seg < 1 ? (1.6 + 2.3 * (1 - seg)) : (1.6 + 2.3 * (seg - 1))
          particles.push({
            x, y,
            vx: Math.cos(a) * radius * scale,
            vy: Math.sin(a) * radius * scale,
            drag: 0.962, gravity: 0.03, alpha: 1,
            decay: 0.011 + Math.random() * 0.004,
            size: 1.85, pal: PALETTES[0],
            trail: [], maxTrail: 8,
            glitter: true, glitterPhase: i
          })
        }
        return
      }

      if (shellType === 'willow') {
        const count = 78
        for (let i = 0; i < count; i++) {
          const a = (Math.PI * 2 * i) / count + (Math.random() - 0.5) * 0.14
          const sp = (1.8 + Math.random() * 3.7) * scale
          particles.push({
            x, y,
            vx: Math.cos(a) * sp,
            vy: Math.sin(a) * sp - 0.5,
            drag: 0.968, gravity: 0.062, alpha: 1,
            decay: 0.0078 + Math.random() * 0.004,
            size: 1.7 + Math.random() * 1.0, pal: PALETTES[0],
            trail: [], maxTrail: 12,
            glitter: Math.random() < 0.7, glitterPhase: Math.random() * 6.28
          })
        }
        return
      }

      if (shellType === 'pistil') {
        for (let i = 0; i < 68; i++) {
          const a = (Math.PI * 2 * i) / 68 + (Math.random() - 0.5) * 0.08
          const sp = (3.1 + Math.random() * 1.6) * scale
          particles.push({
            x, y,
            vx: Math.cos(a) * sp,
            vy: Math.sin(a) * sp,
            drag: 0.962, gravity: 0.038, alpha: 1,
            decay: 0.0105 + Math.random() * 0.005,
            size: 1.8 + Math.random() * 0.8, pal,
            trail: [], maxTrail: 10,
            glitter: Math.random() < 0.45, glitterPhase: Math.random() * 6.28
          })
        }
        for (let i = 0; i < 32; i++) {
          const a = (Math.PI * 2 * i) / 32
          const sp = (1.25 + Math.random() * 1.05) * scale
          particles.push({
            x, y,
            vx: Math.cos(a) * sp,
            vy: Math.sin(a) * sp,
            drag: 0.955, gravity: 0.03, alpha: 1,
            decay: 0.013 + Math.random() * 0.005,
            size: 1.6, pal: PALETTES[0],
            trail: [], maxTrail: 7,
            glitter: true, glitterPhase: Math.random() * 6.28
          })
        }
        return
      }

      for (let i = 0; i < 74; i++) {
        const a = Math.random() * Math.PI * 2
        const sp = (1.6 + Math.random() * 3.3) * scale
        particles.push({
          x, y,
          vx: Math.cos(a) * sp,
          vy: Math.sin(a) * sp,
          drag: 0.964, gravity: 0.042, alpha: 1,
          decay: 0.01 + Math.random() * 0.005,
          size: 1.6 + Math.random() * 1.0, pal,
          trail: [], maxTrail: 10,
          glitter: Math.random() < 0.5, glitterPhase: Math.random() * 6.28
        })
      }
    }

    const launchRocket = (targetX: number, targetY: number, shellType?: ShellType, palIdx?: number) => {
      const startX = targetX + (Math.random() - 0.5) * 56
      const startY = H - 30
      const distY = Math.max(120, startY - targetY)
      const flight = 26 + Math.random() * 12
      const g = 0.11
      const vy = -(distY / flight + 0.5 * g * flight)
      const vx = (targetX - startX) / flight
      const pal = PALETTES[palIdx ?? Math.floor(Math.random() * PALETTES.length)]
      rockets.push({
        x: startX, y: startY, vx, vy, g,
        targetY, life: 0, maxLife: flight,
        trail: [], pal,
        shellType: shellType || pickShell()
      })
    }
    launchRef.current = launchRocket

    const spawnTextFirework = (text: string, centerYRatio: number, fontSizePx: number, palIdx: number, scatterScale = 1) => {
      const off = document.createElement('canvas')
      const octx = off.getContext('2d')
      if (!octx) return
      const ow = Math.min(W * 0.94, 520)
      const oh = Math.ceil(fontSizePx * 1.55)
      off.width = Math.ceil(ow)
      off.height = oh
      octx.clearRect(0, 0, off.width, off.height)
      octx.font = `900 ${fontSizePx}px "PingFang SC", "Microsoft YaHei", "SF Pro Display", sans-serif`
      octx.textAlign = 'center'
      octx.textBaseline = 'middle'
      octx.fillStyle = '#ffffff'
      octx.fillText(text, off.width / 2, off.height / 2)

      const img = octx.getImageData(0, 0, off.width, off.height).data
      const step = fontSizePx > 56 ? 4 : 3
      const originX = (W - off.width) / 2
      const originY = H * centerYRatio - off.height / 2
      const pal = PALETTES[palIdx]
      const cx = W * 0.5
      const cy = H * centerYRatio

      flashes.push({
        x: cx, y: cy,
        r: Math.min(W, H) * 0.72,
        alpha: 0.36, decay: 0.012, rgb: pal.glow
      })

      for (let py = 0; py < off.height; py += step) {
        for (let px = 0; px < off.width; px += step) {
          if (img[(py * off.width + px) * 4 + 3] > 130) {
            const tx = originX + px
            const ty = originY + py
            const ang = Math.atan2(ty - cy, tx - cx) + (Math.random() - 0.5) * 0.4
            const burstR = (10 + Math.random() * 26) * scatterScale
            textParticles.push({
              x: cx + Math.cos(ang) * burstR,
              y: cy + Math.sin(ang) * burstR,
              tx, ty,
              vx: Math.cos(ang) * (2.6 + Math.random() * 3.0),
              vy: Math.sin(ang) * (2.6 + Math.random() * 3.0),
              size: (fontSizePx > 56 ? 2.1 : 1.75) + Math.random() * 0.9,
              pal: Math.random() < 0.22 ? PALETTES[1] : pal,
              twinkle: Math.random() * Math.PI * 2,
              dropTimer: 26 + Math.floor(Math.random() * 75)
            })
          }
        }
      }

      for (let i = 0; i < 40; i++) {
        const a = (Math.PI * 2 * i) / 40
        const sp = 3.2 + Math.random() * 2.1
        particles.push({
          x: cx, y: cy,
          vx: Math.cos(a) * sp * 1.45,
          vy: Math.sin(a) * sp * 0.78,
          drag: 0.955, gravity: 0.03, alpha: 1,
          decay: 0.015 + Math.random() * 0.007,
          size: 1.8, pal,
          trail: [], maxTrail: 8,
          glitter: true, glitterPhase: Math.random() * 6
        })
      }
    }

    const schedule = (fn: () => void, ms: number) => {
      timers.push(window.setTimeout(() => { if (!disposed) fn() }, ms))
    }

    // 编排盛大跨年烟花秀
    schedule(() => {
      burst(W * 0.22, H * 0.20, 'pistil', PALETTES[1])
      burst(W * 0.78, H * 0.21, 'pistil', PALETTES[2])
      launchRocket(W * 0.50, H * 0.17, 'willow', 0)
    }, 60)

    schedule(() => {
      const yearSize = Math.min(92, Math.max(66, Math.floor(W * 0.21)))
      spawnTextFirework('2027', 0.27, yearSize, 0, 1.15)
    }, 540)

    schedule(() => {
      const cnSize = Math.min(62, Math.max(42, Math.floor(W * 0.135)))
      spawnTextFirework('新年快乐', 0.42, cnSize, 1, 1.0)
      launchRocket(W * 0.18, H * 0.15, 'willow', 0)
      launchRocket(W * 0.82, H * 0.15, 'heart', 3)
    }, 1220)

    schedule(() => {
      setSquadEntered(true)
    }, 1680)

    // 压轴连环大齐射
    const salvo: Array<[number, number, ShellType, number]> = [
      [0.16, 0.24, 'pistil', 1],
      [0.34, 0.16, 'willow', 0],
      [0.50, 0.20, 'star', 0],
      [0.66, 0.16, 'heart', 3],
      [0.84, 0.24, 'pistil', 2]
    ]
    salvo.forEach(([xr, yr, sh, pi], idx) => {
      schedule(() => launchRocket(W * xr, H * yr, sh, pi), 2400 + idx * 95)
    })

    schedule(() => {
      launchRocket(W * 0.26, H * 0.18, 'willow', 0)
      launchRocket(W * 0.52, H * 0.14, 'pistil', 4)
      launchRocket(W * 0.74, H * 0.18, 'willow', 0)
    }, 3750)

    if (previewMode) {
      schedule(() => {
        launchRocket(W * 0.22, H * 0.16, 'heart', 3)
        launchRocket(W * 0.78, H * 0.16, 'star', 0)
      }, 5400)
      schedule(() => {
        launchRocket(W * 0.35, H * 0.18, 'willow', 0)
        launchRocket(W * 0.65, H * 0.18, 'pistil', 2)
      }, 7200)
    }

    let tick = 0
    const render = () => {
      if (disposed) return
      tick += 0.04

      const sky = ctx.createLinearGradient(0, 0, 0, H)
      sky.addColorStop(0, '#040712')
      sky.addColorStop(0.5, '#091126')
      sky.addColorStop(0.84, '#151833')
      sky.addColorStop(1, '#1d192c')
      ctx.globalCompositeOperation = 'source-over'
      ctx.fillStyle = sky
      ctx.fillRect(0, 0, W, H)

      for (let i = 0; i < stars.length; i++) {
        const s = stars[i]
        const a = s.a * (0.6 + 0.4 * Math.sin(tick * s.speed + s.phase))
        ctx.fillStyle = `rgba(232, 240, 255, ${a.toFixed(3)})`
        ctx.beginPath()
        ctx.arc(s.x, s.y, s.r, 0, Math.PI * 2)
        ctx.fill()
      }

      // 实时将烟花天光同步映照到 3D 角色边缘反光
      let totalFlash = 0
      for (let i = 0; i < flashes.length; i++) totalFlash += flashes[i].alpha
      if (squadRef.current) {
        squadRef.current.style.setProperty('--fw-glow', Math.min(0.65, 0.12 + totalFlash * 1.15).toFixed(3))
        squadRef.current.style.setProperty('--fw-bright', Math.min(1.16, 0.98 + totalFlash * 0.36).toFixed(3))
      }

      ctx.globalCompositeOperation = 'lighter'
      for (let i = flashes.length - 1; i >= 0; i--) {
        const f = flashes[i]
        const [r, g, b] = f.rgb
        const grad = ctx.createRadialGradient(f.x, f.y, 0, f.x, f.y, f.r)
        grad.addColorStop(0, `rgba(${r}, ${g}, ${b}, ${(f.alpha * 0.95).toFixed(3)})`)
        grad.addColorStop(0.42, `rgba(${r}, ${g}, ${b}, ${(f.alpha * 0.34).toFixed(3)})`)
        grad.addColorStop(1, `rgba(${r}, ${g}, ${b}, 0)`)
        ctx.fillStyle = grad
        ctx.beginPath()
        ctx.arc(f.x, f.y, f.r, 0, Math.PI * 2)
        ctx.fill()
        f.alpha -= f.decay
        f.r *= 1.008
        if (f.alpha <= 0.004) flashes.splice(i, 1)
      }

      for (let i = rockets.length - 1; i >= 0; i--) {
        const rk = rockets[i]
        rk.trail.push({ x: rk.x, y: rk.y })
        if (rk.trail.length > 10) rk.trail.shift()
        rk.x += rk.vx + Math.sin(rk.life * 0.6) * 0.18
        rk.y += rk.vy
        rk.vy += rk.g
        rk.life += 1

        if (rk.trail.length > 1) {
          for (let t = 1; t < rk.trail.length; t++) {
            const frac = t / rk.trail.length
            ctx.strokeStyle = `rgba(255, 224, 152, ${(frac * 0.68).toFixed(3)})`
            ctx.lineWidth = frac * 2.2
            ctx.beginPath()
            ctx.moveTo(rk.trail[t - 1].x, rk.trail[t - 1].y)
            ctx.lineTo(rk.trail[t].x, rk.trail[t].y)
            ctx.stroke()
          }
        }
        ctx.fillStyle = '#fffdf4'
        ctx.beginPath()
        ctx.arc(rk.x, rk.y, 2.2, 0, Math.PI * 2)
        ctx.fill()

        if (rk.life >= rk.maxLife || rk.vy >= -0.4 || rk.y <= rk.targetY) {
          burst(rk.x, rk.y, rk.shellType, rk.pal)
          rockets.splice(i, 1)
        }
      }

      for (let i = particles.length - 1; i >= 0; i--) {
        const p = particles[i]
        p.trail.push({ x: p.x, y: p.y })
        if (p.trail.length > p.maxTrail) p.trail.shift()
        p.vx *= p.drag
        p.vy = p.vy * p.drag + p.gravity
        p.x += p.vx
        p.y += p.vy
        p.alpha -= p.decay
        if (p.alpha <= 0.015) {
          particles.splice(i, 1)
          continue
        }

        const len = p.trail.length
        if (len > 1) {
          const [r, g, b] = p.pal.glow
          for (let t = 1; t < len; t++) {
            const frac = t / len
            ctx.strokeStyle = `rgba(${r}, ${g}, ${b}, ${(p.alpha * frac * frac * 0.78).toFixed(3)})`
            ctx.lineWidth = Math.max(0.5, p.size * frac * 0.95)
            ctx.beginPath()
            ctx.moveTo(p.trail[t - 1].x, p.trail[t - 1].y)
            ctx.lineTo(p.trail[t].x, p.trail[t].y)
            ctx.stroke()
          }
        }

        let headAlpha = p.alpha
        let headSize = p.size
        if (p.glitter && p.alpha < 0.62) {
          const pulse = 0.5 + 0.5 * Math.sin(tick * 16 + p.glitterPhase)
          headAlpha = p.alpha * (0.38 + pulse * 0.95)
          headSize = p.size * (0.72 + pulse * 0.65)
        }
        ctx.fillStyle = p.alpha > 0.7 ? p.pal.core : p.pal.mid
        ctx.globalAlpha = Math.min(1, headAlpha)
        ctx.beginPath()
        ctx.arc(p.x, p.y, headSize, 0, Math.PI * 2)
        ctx.fill()
        ctx.globalAlpha = 1
      }

      for (let i = 0; i < textParticles.length; i++) {
        const tp = textParticles[i]
        const dx = tp.tx - tp.x
        const dy = tp.ty - tp.y
        tp.vx = tp.vx * 0.84 + dx * 0.14
        tp.vy = tp.vy * 0.84 + dy * 0.14
        tp.x += tp.vx
        tp.y += tp.vy

        tp.dropTimer -= 1
        if (tp.dropTimer <= 0 && particles.length < 720) {
          tp.dropTimer = 68 + Math.floor(Math.random() * 110)
          particles.push({
            x: tp.x, y: tp.y,
            vx: (Math.random() - 0.5) * 0.5,
            vy: 0.4 + Math.random() * 0.8,
            drag: 0.98, gravity: 0.032, alpha: 0.82, decay: 0.022,
            size: 1.15, pal: tp.pal,
            trail: [], maxTrail: 4,
            glitter: true, glitterPhase: Math.random() * 6
          })
        }

        const pulse = 0.72 + 0.28 * Math.sin(tick * 8 + tp.twinkle)
        const jx = (Math.random() - 0.5) * 0.55
        const jy = (Math.random() - 0.5) * 0.55
        const [r, g, b] = tp.pal.glow
        ctx.fillStyle = `rgba(${r}, ${g}, ${b}, ${(0.24 * pulse).toFixed(3)})`
        ctx.beginPath()
        ctx.arc(tp.x + jx, tp.y + jy, tp.size * 2.5, 0, Math.PI * 2)
        ctx.fill()

        ctx.fillStyle = pulse > 0.85 ? tp.pal.core : tp.pal.mid
        ctx.beginPath()
        ctx.arc(tp.x + jx, tp.y + jy, tp.size * (0.85 + pulse * 0.25), 0, Math.PI * 2)
        ctx.fill()
      }

      rafId = window.requestAnimationFrame(render)
    }

    rafId = window.requestAnimationFrame(render)

    return () => {
      disposed = true
      launchRef.current = null
      window.cancelAnimationFrame(rafId)
      window.clearInterval(countInterval)
      window.clearTimeout(closeTimeout)
      timers.forEach((id) => window.clearTimeout(id))
      window.removeEventListener('resize', resize)
    }
  }, [dismiss, durationSec, previewMode])

  const handleSkyTap = (e: PointerEvent<HTMLDivElement>) => {
    const target = e.target as HTMLElement | null
    if (target?.closest('button')) return
    const h = window.innerHeight
    const y = Math.min(h * 0.56, Math.max(h * 0.10, e.clientY))
    launchRef.current?.(e.clientX, y)
    haptic('light')
  }

  const handleCharTap = (char: CharacterSpec, e: PointerEvent<HTMLButtonElement>) => {
    e.stopPropagation()
    haptic('medium')
    setLeapingId(null)
    window.requestAnimationFrame(() => setLeapingId(char.id))
    const rect = e.currentTarget.getBoundingClientRect()
    const cx = rect.left + rect.width / 2
    const h = window.innerHeight
    launchRef.current?.(cx, h * (0.14 + Math.random() * 0.16), char.shell, char.palIdx)
  }

  const content = (
    <div
      className={`ny27-splash${fading ? ' is-fading' : ''}`}
      role="dialog"
      aria-modal="true"
      aria-label="2027 新年快乐开屏烟花"
      onPointerDown={handleSkyTap}
    >
      {!reducedMotion ? <canvas ref={canvasRef} className="ny27-canvas" /> : (
        <div className="ny27-reduced-title">
          <strong>2027</strong>
          <span>新年快乐</span>
        </div>
      )}

      <button
        type="button"
        className="ny27-skip"
        onClick={(e) => {
          e.stopPropagation()
          haptic('light')
          dismiss()
        }}
        aria-label="跳过新年开屏"
      >
        <span>跳过</span>
        <em>{secondsLeft}s</em>
      </button>

      <div className={`ny27-banner${squadEntered ? ' is-show' : ''}`}>
        <div className="ny27-pill">
          <i />
          <span>河南科技大学 · 科小喵贺岁</span>
          <i />
        </div>
        <div className="ny27-desc">新岁启封 · 喜气“羊羊” · 万事胜意</div>
      </div>

      <div className="ny27-meadow">
        <div className="ny27-hill-back" />
        <div className="ny27-hill-front" />
        <div className="ny27-squad" ref={squadRef}>
          {SQUAD.map((char) => (
            <button
              key={char.id}
              type="button"
              className={`ny27-char ${char.tier}${squadEntered ? ' is-entered' : ''}${leapingId === char.id ? ' is-leaping' : ''}`}
              style={{
                '--ny-delay': `${char.delayMs}ms`,
                '--ny-bdur': `${char.bounceSec}s`,
                '--ny-tilt': `${char.tiltDeg}deg`
              } as CSSProperties}
              onPointerDown={(e) => handleCharTap(char, e)}
              aria-label={`${char.name}：点击发射新年烟花`}
            >
              <span className="ny27-shout">{char.shout}</span>
              <img className="ny27-char-img" src={spriteUrl(char.id)} alt={char.name} draggable={false} />
              <span className="ny27-shadow" aria-hidden="true" />
              <span className="ny27-name">{char.name}</span>
            </button>
          ))}
        </div>
      </div>
    </div>
  )

  return typeof document !== 'undefined' ? createPortal(content, document.body) : null
}
