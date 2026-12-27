import { useState } from 'react'
import { Icon } from '../icons'
import { Modal } from './ui'
import { haptic } from '../haptics'
import {
  DDL_SNOOZE_MS,
  formatDdlCountdown,
  type DdlRescuePlan,
  type DdlRescuePrefs
} from '../lib/chaoxing-ddl'
import {
  isAndroidNativePushSupported,
  openNativeExactAlarmSettings,
  openNativeFullScreenIntentSettings,
  openNativeOverlaySettings,
  scheduleNativeDdlPopupTest
} from '../android/lib/native-push'

type DdlAlertModalProps = {
  prefs: DdlRescuePrefs
  plan: DdlRescuePlan
  onChange: (next: DdlRescuePrefs) => void
  onOpenItem?: (url: string, title: string) => void
  onToast?: (msg: string) => void
  onClose: () => void
}

export function DdlAlertModal({
  prefs,
  plan,
  onChange,
  onOpenItem,
  onToast,
  onClose
}: DdlAlertModalProps) {
  const [testing, setTesting] = useState(false)
  const nativeSupported = isAndroidNativePushSupported()
  const allItems = plan.items

  function toggleStrongAlert() {
    haptic('light')
    onChange({ ...prefs, strongAlert3h: !prefs.strongAlert3h })
  }

  function snoozeItem(key: string) {
    haptic('light')
    onChange({
      ...prefs,
      snoozedUntil: {
        ...prefs.snoozedUntil,
        [key]: Date.now() + DDL_SNOOZE_MS
      }
    })
    onToast?.('已延后 30 分钟提醒')
  }

  async function handleTestPopup() {
    if (testing) return
    setTesting(true)
    haptic('light')
    try {
      const res = await scheduleNativeDdlPopupTest({ delaySeconds: 5 })
      if (res.scheduled) {
        onToast?.('已安排 5 秒后弹出 DDL 强提醒测试')
      } else {
        onToast?.('测试排程失败，请先检查通知与精确闹钟权限')
      }
    } finally {
      setTesting(false)
    }
  }

  return (
    <Modal title="学习通 3 小时 DDL 强提醒" onClose={onClose}>
      <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
        <div
          style={{
            padding: '10px 12px',
            borderRadius: 12,
            background: 'var(--accent-soft)',
            fontSize: 12.5,
            lineHeight: 1.55,
            color: 'var(--text)'
          }}
        >
          纯本机根据学习通作业与考试剩余时间排程，截止前 <strong>3 小时</strong> 与 <strong>1 小时</strong> 弹出锁屏/悬浮强提醒，绝不上传任何课程或个人数据。
        </div>

        <div
          style={{
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
            gap: 12,
            padding: '10px 12px',
            borderRadius: 14,
            background: 'var(--raised)'
          }}
        >
          <div>
            <div style={{ fontWeight: 700, fontSize: 14.5 }}>开启 3 小时手机级强提醒</div>
            <div style={{ fontSize: 12, color: 'var(--muted)', marginTop: 2 }}>
              {prefs.strongAlert3h
                ? '已开启，临近 3h / 1h 将触发高优通知与防误触强弹窗'
                : '默认关闭；开启后才会申请或使用锁屏/悬浮强提醒'}
            </div>
          </div>
          <button
            type="button"
            className={`sheet-btn ${prefs.strongAlert3h ? 'sheet-btn-primary' : 'sheet-btn-cancel'}`}
            style={{ flex: '0 0 auto', height: 34, minWidth: 68, padding: '0 14px', fontSize: 13 }}
            onClick={toggleStrongAlert}
          >
            {prefs.strongAlert3h ? '已开启' : '已关闭'}
          </button>
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <div style={{ fontSize: 12.5, fontWeight: 600, color: 'var(--muted)' }}>
            72 小时内临近截止（{allItems.length} 项）
          </div>
          {allItems.length === 0 ? (
            <div
              style={{
                padding: '14px 12px',
                borderRadius: 12,
                background: 'var(--raised)',
                fontSize: 12.5,
                color: 'var(--muted)',
                textAlign: 'center'
              }}
            >
              未来 72 小时内暂无紧急学习通作业或考试
            </div>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8, maxHeight: 220, overflowY: 'auto' }}>
              {allItems.slice(0, 8).map((item) => {
                const cd = formatDdlCountdown(item.remainingMs)
                const isCritical = item.severity === 'critical'
                return (
                  <div
                    key={item.key}
                    style={{
                      padding: '10px 12px',
                      borderRadius: 12,
                      background: 'var(--raised)',
                      borderLeft: `3px solid ${isCritical ? '#ef4444' : item.severity === 'soon' ? '#f59e0b' : 'var(--accent)'}`,
                      display: 'flex',
                      justifyContent: 'space-between',
                      alignItems: 'center',
                      gap: 10
                    }}
                  >
                    <div style={{ minWidth: 0 }}>
                      <div
                        style={{
                          fontWeight: 700,
                          fontSize: 13.5,
                          overflow: 'hidden',
                          textOverflow: 'ellipsis',
                          whiteSpace: 'nowrap'
                        }}
                      >
                        {item.title}
                      </div>
                      <div style={{ fontSize: 11.5, color: 'var(--muted)', marginTop: 2 }}>
                        {item.course} · 剩余 <strong style={{ color: isCritical ? '#ef4444' : 'var(--text)' }}>{cd.compact}</strong>
                      </div>
                    </div>
                    <div style={{ display: 'flex', gap: 6, flexShrink: 0 }}>
                      <button
                        type="button"
                        className="softbtn"
                        style={{ padding: '4px 8px', fontSize: 11.5 }}
                        onClick={() => snoozeItem(item.key)}
                      >
                        延后30分
                      </button>
                      {item.url && onOpenItem ? (
                        <button
                          type="button"
                          className="softbtn"
                          style={{ padding: '4px 8px', fontSize: 11.5 }}
                          onClick={() => {
                            onClose()
                            onOpenItem(item.url, item.title)
                          }}
                        >
                          去提交
                        </button>
                      ) : null}
                    </div>
                  </div>
                )
              })}
            </div>
          )}
        </div>

        {nativeSupported ? (
          <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
            <button
              type="button"
              className="softbtn"
              style={{ fontSize: 12, padding: '6px 10px' }}
              onClick={() => void openNativeFullScreenIntentSettings()}
            >
              锁屏全屏弹窗权限
            </button>
            <button
              type="button"
              className="softbtn"
              style={{ fontSize: 12, padding: '6px 10px' }}
              onClick={() => void openNativeOverlaySettings()}
            >
              悬浮窗权限（亮屏直弹）
            </button>
            <button
              type="button"
              className="softbtn"
              style={{ fontSize: 12, padding: '6px 10px' }}
              onClick={() => void openNativeExactAlarmSettings()}
            >
              精确闹钟权限
            </button>
          </div>
        ) : null}

        <div className="sheet-actions">
          {nativeSupported ? (
            <button
              type="button"
              className="sheet-btn sheet-btn-cancel"
              disabled={testing}
              onClick={() => void handleTestPopup()}
            >
              <Icon name="warning" /> {testing ? '排程中…' : '5 秒后试弹'}
            </button>
          ) : null}
          <button type="button" className="sheet-btn sheet-btn-primary" onClick={onClose}>
            完成
          </button>
        </div>
      </div>
    </Modal>
  )
}
