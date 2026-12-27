import { useCallback, useEffect, useRef } from 'react'
import { toast as sonnerToast } from 'sonner'

/** 轻提示：统一桥接 Sonner 苹果堆叠式弹簧胶囊 */
export function useToast(duration = 2400) {
  const toast = useCallback(
    (msg: string) => {
      const text = String(msg || '').trim()
      if (!text) return
      if (/失败|错误|无效/.test(text)) {
        sonnerToast.error(text, { duration })
      } else if (/未检测|暂未|请先|尚未/.test(text)) {
        sonnerToast.warning(text, { duration })
      } else if (/成功|已同步|已复制|已开启|已标记|已还原|已清除|已识别|已完成|已安排/.test(text)) {
        sonnerToast.success(text, { duration })
      } else {
        sonnerToast(text, { duration })
      }
    },
    [duration]
  )
  return { message: '', toast }
}

const backHandlers: Array<() => boolean> = []

function dispatchAndroidBack(): boolean {
  for (let i = backHandlers.length - 1; i >= 0; i--) {
    if (backHandlers[i]()) return true
  }
  return false
}

/** 原生 MainActivity 会把 Android 返回键转到 window.__haustBack；按 LIFO 栈分发，返回 true 表示已消费 */
export function useAndroidBack(handler: () => boolean, fallback = false) {
  const ref = useRef(handler)
  ref.current = handler
  useEffect(() => {
    const entry = () => ref.current()
    if (fallback) backHandlers.unshift(entry)
    else backHandlers.push(entry)
    ;(window as any).__haustBack = dispatchAndroidBack
    return () => {
      const idx = backHandlers.lastIndexOf(entry)
      if (idx >= 0) backHandlers.splice(idx, 1)
      if (backHandlers.length === 0) {
        delete (window as any).__haustBack
      }
    }
  }, [fallback])
}
