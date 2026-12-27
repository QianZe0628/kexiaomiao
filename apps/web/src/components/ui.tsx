import { useEffect, useId, useRef, useState, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { Drawer } from 'vaul'
import { motion } from 'motion/react'
import { Icon } from '../icons'
import { useAndroidBack } from '../hooks'
import { AppGlassButton, AppHeader } from './AppGlassKit'

/** 页头：全站统一悬浮渐隐液态玻璃顶栏（左侧液态玻璃返回圆钮 + 右侧刷新/附加玻璃圆钮） */
export function PageHeader({
  title,
  sub,
  subAbove,
  refreshing,
  onRefresh,
  action,
  extra,
  onBack
}: {
  title: string
  sub: string
  /** Iris Keepsake 根页头：将日期/副标题放在粗体大标题上方 */
  subAbove?: boolean
  /** 旧调用保留的可选参数，新版视觉不再显示英文眉标 */
  eyebrow?: string
  refreshing: boolean
  onRefresh: () => void
  action?: { icon: string; label: string; onClick: () => void; dot?: boolean }
  extra?: ReactNode
  onBack?: () => void
}) {
  return (
    <AppHeader
      title={title}
      sub={sub}
      subAbove={subAbove}
      onBack={onBack}
      right={
        <>
          {extra}
          <AppGlassButton
            variant="icon"
            className={`refresh ${refreshing ? 'spin' : ''}`}
            aria-label={refreshing ? '正在刷新' : '刷新数据'}
            aria-busy={refreshing}
            disabled={refreshing}
            onClick={onRefresh}
          >
            <Icon name="refresh" />
          </AppGlassButton>
          {action ? (
            <AppGlassButton variant="icon" aria-label={action.label} onClick={action.onClick}>
              <Icon name={action.icon} />
              {action.dot ? <i className="dot" /> : null}
            </AppGlassButton>
          ) : null}
        </>
      }
    />
  )
}
export function SectionHead({ title, link, onLink }: { title: ReactNode; link?: string; onLink?: () => void }) {
  return (
    <div className="sectionhead">
      <h2>{title}</h2>
      {link ? (
        <button className="link" onClick={onLink}>
          {link}
          <Icon name="arrow" />
        </button>
      ) : null}
    </div>
  )
}

export function Empty({
  title,
  sub,
  icon = 'sun',
  children
}: {
  title: string
  sub?: string
  icon?: string
  children?: ReactNode
}) {
  return (
    <div className="card empty">
      <Icon name={icon} />
      <p>{title}</p>
      {sub ? <small>{sub}</small> : null}
      {children}
    </div>
  )
}

/** 弹窗：基于 Vaul (emilkowalski/vaul) 复刻 Apple UISheetPresentationController 跟手抽屉；全屏 page 模式走 Motion 真物理弹簧 */
export function Modal({
  title,
  onClose,
  children,
  label,
  page = false
}: {
  title: string
  onClose: () => void
  children: ReactNode
  label?: string
  page?: boolean
}) {
  const titleId = useId()
  const onCloseRef = useRef(onClose)
  onCloseRef.current = onClose
  const [open, setOpen] = useState(true)
  const closeTimer = useRef<number | undefined>(undefined)

  const dismiss = () => {
    if (!open) return
    setOpen(false)
    window.clearTimeout(closeTimer.current)
    closeTimer.current = window.setTimeout(() => {
      onCloseRef.current()
    }, 260)
  }

  useEffect(() => () => window.clearTimeout(closeTimer.current), [])

  useAndroidBack(() => {
    dismiss()
    return true
  })

  if (typeof document === 'undefined') return null

  if (page) {
    return createPortal(
      <motion.div
        className="backdrop backdrop-page"
        initial={{ opacity: 0 }}
        animate={{ opacity: open ? 1 : 0 }}
        transition={{ duration: 0.22 }}
      >
        <motion.section
          className="dialog"
          role="dialog"
          aria-modal="true"
          aria-label={label}
          aria-labelledby={label ? undefined : titleId}
          initial={{ y: 44, opacity: 0, scale: 0.985 }}
          animate={open ? { y: 0, opacity: 1, scale: 1 } : { y: 36, opacity: 0, scale: 0.985 }}
          transition={{ type: 'spring', stiffness: 380, damping: 34, mass: 0.85 }}
        >
          <div className="dialog-top">
            <AppGlassButton variant="icon" aria-label="返回" onClick={dismiss}>
              <Icon name="left" />
            </AppGlassButton>
            <h2 id={titleId}>{title}</h2>
          </div>
          {children}
        </motion.section>
      </motion.div>,
      document.body
    )
  }

  return (
    <Drawer.Root
      open={open}
      onOpenChange={(next) => {
        if (!next) dismiss()
      }}
      shouldScaleBackground
      setBackgroundColorOnScale={false}
    >
      <Drawer.Portal>
        <Drawer.Overlay className="vaul-overlay" />
        <Drawer.Content
          className="vaul-sheet dialog"
          aria-label={label}
          aria-labelledby={label ? undefined : titleId}
        >
          <div className="vaul-handle-wrap" aria-hidden="true">
            <Drawer.Handle className="vaul-handle" />
          </div>
          <div className="dialog-top vaul-header">
            <Drawer.Title id={titleId} asChild>
              <h2>{title}</h2>
            </Drawer.Title>
            <AppGlassButton variant="icon" aria-label="关闭弹窗" onClick={dismiss}>
              <Icon name="close" />
            </AppGlassButton>
          </div>
          <div className="vaul-scroll-body">{children}</div>
        </Drawer.Content>
      </Drawer.Portal>
    </Drawer.Root>
  )
}
