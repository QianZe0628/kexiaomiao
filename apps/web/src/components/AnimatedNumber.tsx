import { useEffect, useState } from 'react'
import { useSpring } from 'motion/react'

type AnimatedNumberProps = {
  value: number
  decimals?: number
  prefix?: string
  suffix?: string
  className?: string
}

/**
 * 基于 Motion useSpring 的真物理弹簧数字滚动组件：
 * - 任意快速连续变化均实时无缝接力，零跳变；
 * - 强制 tabular-nums 防止数字宽度抖动。
 */
export function AnimatedNumber({
  value,
  decimals = 2,
  prefix = '',
  suffix = '',
  className = ''
}: AnimatedNumberProps) {
  const safeTarget = Number.isFinite(value) ? value : 0
  const spring = useSpring(safeTarget, { stiffness: 200, damping: 26, mass: 0.75 })
  const [text, setText] = useState(() => safeTarget.toFixed(decimals))

  useEffect(() => {
    spring.set(safeTarget)
  }, [spring, safeTarget])

  useEffect(() => {
    return spring.on('change', (latest) => {
      setText(Number.isFinite(latest) ? latest.toFixed(decimals) : safeTarget.toFixed(decimals))
    })
  }, [spring, decimals, safeTarget])

  return (
    <span className={`tabular-num${className ? ` ${className}` : ''}`}>
      {prefix}
      {text}
      {suffix}
    </span>
  )
}
