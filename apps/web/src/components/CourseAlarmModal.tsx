import { useMemo, useState } from 'react'
import { Icon } from '../icons'
import { Modal } from './ui'
import { haptic } from '../haptics'
import type { CourseTable, Exam } from '../types'
import {
  buildNext7DaysAlarmPreview,
  type CourseAlarmMode,
  type CourseAlarmPrefs
} from '../lib/course-alarm'
import {
  isAndroidNativePushSupported,
  openNativeExactAlarmSettings,
  openNativeFullScreenIntentSettings,
  scheduleNativeWakeupAlarmTest
} from '../android/lib/native-push'

type CourseAlarmModalProps = {
  prefs: CourseAlarmPrefs
  table: CourseTable | null
  currentWeek: number
  exams: Exam[]
  onChange: (next: CourseAlarmPrefs) => void
  onToast?: (msg: string) => void
  onClose: () => void
}

const MODE_OPTIONS: Array<{ value: CourseAlarmMode; label: string; desc: string }> = [
  { value: 'first-class', label: '每日首节', desc: '每天只按第一节课响一次' },
  { value: 'morning-only', label: '仅上午课', desc: '下午才有课则不叫醒' },
  { value: 'every-class', label: '每段课前', desc: '当天每段课前分别响铃' }
]

const EARLY_LEADS = [25, 30, 40, 50, 60]
const NORMAL_LEADS = [15, 20, 30, 45]
const SNOOZE_OPTIONS = [5, 10, 15]

export function CourseAlarmModal({
  prefs,
  table,
  currentWeek,
  exams,
  onChange,
  onToast,
  onClose
}: CourseAlarmModalProps) {
  const [testing, setTesting] = useState(false)
  const nativeSupported = isAndroidNativePushSupported()

  const preview = useMemo(
    () =>
      buildNext7DaysAlarmPreview({
        table,
        currentWeek,
        exams,
        prefs: { ...prefs, enabled: true }
      }),
    [table, currentWeek, exams, prefs]
  )

  function patch(partial: Partial<CourseAlarmPrefs>) {
    haptic('light')
    onChange({ ...prefs, ...partial })
  }

  async function handleTestRing() {
    if (testing) return
    setTesting(true)
    haptic('light')
    try {
      const res = await scheduleNativeWakeupAlarmTest({
        delaySeconds: 5,
        snoozeMinutes: prefs.snoozeMinutes
      })
      if (res.scheduled) {
        onToast?.('已安排 5 秒后试响（可锁屏体验全屏响铃）')
      } else {
        onToast?.('试响失败，请检查闹钟与通知权限')
      }
    } finally {
      setTesting(false)
    }
  }

  return (
    <Modal title="每日课表自动真响铃闹钟" onClose={onClose}>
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
          基于本机课表与单双周自动排程，使用 Android 独立 <strong>USAGE_ALARM 闹钟通道</strong> 渐强响铃（静音/勿扰可响、无课日自动不响，退出账号自动取消）。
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
            <div style={{ fontWeight: 700, fontSize: 14.5 }}>开启课表自动真响铃</div>
            <div style={{ fontSize: 12, color: 'var(--muted)', marginTop: 2 }}>
              {prefs.enabled ? '已开启，按未来 14 天课表与考表自动同步' : '默认关闭，开启后无需每天手动定闹钟'}
            </div>
          </div>
          <button
            type="button"
            className={`sheet-btn ${prefs.enabled ? 'sheet-btn-primary' : 'sheet-btn-cancel'}`}
            style={{ flex: '0 0 auto', height: 34, minWidth: 68, padding: '0 14px', fontSize: 13 }}
            onClick={() => patch({ enabled: !prefs.enabled })}
          >
            {prefs.enabled ? '已开启' : '已关闭'}
          </button>
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <div style={{ fontSize: 12.5, fontWeight: 600, color: 'var(--muted)' }}>触发模式</div>
          <div className="sheet-seg-3">
            {MODE_OPTIONS.map((opt) => (
              <button
                key={opt.value}
                type="button"
                className={`sheet-seg-btn${prefs.mode === opt.value ? ' is-active' : ''}`}
                onClick={() => patch({ mode: opt.value })}
              >
                {opt.label}
              </button>
            ))}
          </div>
          <div style={{ fontSize: 11.5, color: 'var(--muted)' }}>
            {MODE_OPTIONS.find((x) => x.value === prefs.mode)?.desc}
          </div>
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <div style={{ fontSize: 12.5, fontWeight: 600, color: 'var(--muted)' }}>
            早八（09:00 前）提前量：{prefs.earlyLeadMinutes} 分钟
          </div>
          <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
            {EARLY_LEADS.map((m) => (
              <button
                key={m}
                type="button"
                className={`sheet-btn ${prefs.earlyLeadMinutes === m ? 'sheet-btn-primary' : 'sheet-btn-cancel'}`}
                style={{ flex: '0 0 auto', height: 32, minWidth: 52, padding: '0 10px', fontSize: 12.5 }}
                onClick={() => patch({ earlyLeadMinutes: m })}
              >
                {m} 分
              </button>
            ))}
          </div>
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <div style={{ fontSize: 12.5, fontWeight: 600, color: 'var(--muted)' }}>
            常规时段提前量：{prefs.normalLeadMinutes} 分钟
          </div>
          <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
            {NORMAL_LEADS.map((m) => (
              <button
                key={m}
                type="button"
                className={`sheet-btn ${prefs.normalLeadMinutes === m ? 'sheet-btn-primary' : 'sheet-btn-cancel'}`}
                style={{ flex: '0 0 auto', height: 32, minWidth: 52, padding: '0 10px', fontSize: 12.5 }}
                onClick={() => patch({ normalLeadMinutes: m })}
              >
                {m} 分
              </button>
            ))}
          </div>
        </div>

        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
          <span style={{ fontSize: 12.5, fontWeight: 600, color: 'var(--muted)' }}>贪睡再响间隔</span>
          <div style={{ display: 'flex', gap: 6 }}>
            {SNOOZE_OPTIONS.map((m) => (
              <button
                key={m}
                type="button"
                className={`sheet-btn ${prefs.snoozeMinutes === m ? 'sheet-btn-primary' : 'sheet-btn-cancel'}`}
                style={{ flex: '0 0 auto', height: 30, minWidth: 46, padding: '0 10px', fontSize: 12 }}
                onClick={() => patch({ snoozeMinutes: m })}
              >
                {m}分
              </button>
            ))}
          </div>
        </div>

        <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
          <button
            type="button"
            className={`sheet-btn ${prefs.includeExams ? 'sheet-btn-primary' : 'sheet-btn-cancel'}`}
            style={{ flex: '1 1 0%', height: 34, fontSize: 12.5 }}
            onClick={() => patch({ includeExams: !prefs.includeExams })}
          >
            {prefs.includeExams ? '✓ ' : ''}考试日自动叫醒
          </button>
          <button
            type="button"
            className={`sheet-btn ${prefs.skipWeekends ? 'sheet-btn-primary' : 'sheet-btn-cancel'}`}
            style={{ flex: '1 1 0%', height: 34, fontSize: 12.5 }}
            onClick={() => patch({ skipWeekends: !prefs.skipWeekends })}
          >
            {prefs.skipWeekends ? '✓ ' : ''}周末不响
          </button>
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <div style={{ fontSize: 12.5, fontWeight: 600, color: 'var(--muted)' }}>未来 7 天响铃预览</div>
          <div
            style={{
              display: 'flex',
              flexDirection: 'column',
              gap: 6,
              maxHeight: 190,
              overflowY: 'auto',
              padding: '8px 10px',
              borderRadius: 12,
              background: 'var(--raised)'
            }}
          >
            {preview.map((day) => (
              <div
                key={day.dayKey}
                style={{
                  display: 'flex',
                  justifyContent: 'space-between',
                  alignItems: 'center',
                  gap: 8,
                  fontSize: 12.5
                }}
              >
                <span style={{ fontWeight: 600, flexShrink: 0 }}>
                  {day.dateLabel} {day.weekdayLabel}
                  {day.isToday ? ' (今天)' : day.isTomorrow ? ' (明天)' : ''}
                </span>
                {day.alarm ? (
                  <span style={{ color: 'var(--accent)', fontWeight: 700, textAlign: 'right' }}>
                    {day.alarm.alarmClock} · {day.alarm.courseName}
                  </span>
                ) : (
                  <span style={{ color: 'var(--muted)' }}>无课不响</span>
                )}
              </div>
            ))}
          </div>
        </div>

        {nativeSupported ? (
          <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
            <button
              type="button"
              className="softbtn"
              style={{ fontSize: 12, padding: '6px 10px' }}
              onClick={() => void openNativeExactAlarmSettings()}
            >
              精确闹钟权限
            </button>
            <button
              type="button"
              className="softbtn"
              style={{ fontSize: 12, padding: '6px 10px' }}
              onClick={() => void openNativeFullScreenIntentSettings()}
            >
              锁屏全屏响铃权限
            </button>
          </div>
        ) : null}

        <div className="sheet-actions">
          {nativeSupported ? (
            <button
              type="button"
              className="sheet-btn sheet-btn-cancel"
              disabled={testing}
              onClick={() => void handleTestRing()}
            >
              <Icon name="alarm" /> {testing ? '排程中…' : '5 秒后试响'}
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
