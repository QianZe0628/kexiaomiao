import { Icon } from '../icons'
import { Modal } from './ui'
import type { TermReportData } from '../lib/term-report'

type TermReportModalProps = {
  report: TermReportData
  onClose: () => void
}

export function TermReportModal({ report, onClose }: TermReportModalProps) {
  return (
    <Modal title="2026–2027 学期小报告" onClose={onClose}>
      <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
        <div
          style={{
            padding: '16px',
            borderRadius: 16,
            background: 'linear-gradient(135deg, rgba(82, 79, 208, 0.14) 0%, rgba(103, 92, 228, 0.08) 100%)',
            border: '1px solid var(--line)'
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}>
            <span style={{ fontSize: 12, fontWeight: 700, color: 'var(--accent)' }}>
              {report.termTitle} · {report.campusLabel}
            </span>
            <span style={{ fontSize: 11.5, color: 'var(--muted)' }}>第 {report.currentWeek} 周</span>
          </div>
          <div style={{ fontSize: 20, fontWeight: 800, marginTop: 6, color: 'var(--text)' }}>
            {report.personaTitle}
          </div>
          <div style={{ fontSize: 12.5, color: 'var(--muted)', marginTop: 4, lineHeight: 1.55 }}>
            {report.studentLabel} · {report.personaSubtitle}
          </div>
        </div>

        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 8 }}>
          <div style={{ padding: '10px', borderRadius: 12, background: 'var(--raised)', textAlign: 'center' }}>
            <div style={{ fontSize: 18, fontWeight: 800, color: 'var(--text)' }}>{report.activeDaysCount}</div>
            <div style={{ fontSize: 11.5, color: 'var(--muted)', marginTop: 2 }}>活跃天数</div>
          </div>
          <div style={{ padding: '10px', borderRadius: 12, background: 'var(--raised)', textAlign: 'center' }}>
            <div style={{ fontSize: 18, fontWeight: 800, color: 'var(--text)' }}>{report.courseCount}</div>
            <div style={{ fontSize: 11.5, color: 'var(--muted)', marginTop: 2 }}>本学期课程</div>
          </div>
          <div style={{ padding: '10px', borderRadius: 12, background: 'var(--raised)', textAlign: 'center' }}>
            <div style={{ fontSize: 18, fontWeight: 800, color: 'var(--text)' }}>{report.totalCredits.toFixed(1)}</div>
            <div style={{ fontSize: 11.5, color: 'var(--muted)', marginTop: 2 }}>修读学分</div>
          </div>
        </div>

        <div
          style={{
            padding: '12px',
            borderRadius: 14,
            background: 'var(--raised)',
            display: 'flex',
            flexDirection: 'column',
            gap: 8,
            fontSize: 13
          }}
        >
          <div style={{ display: 'flex', justifyContent: 'space-between' }}>
            <span style={{ color: 'var(--muted)' }}>最常打卡教学楼</span>
            <strong>{report.topVenue}</strong>
          </div>
          <div style={{ display: 'flex', justifyContent: 'space-between' }}>
            <span style={{ color: 'var(--muted)' }}>课表节奏</span>
            <strong>{report.busiestDayLabel} · 周均 {report.weeklyClassSlots} 节</strong>
          </div>
          <div style={{ display: 'flex', justifyContent: 'space-between' }}>
            <span style={{ color: 'var(--muted)' }}>考试进度</span>
            <strong>
              {report.examTotal > 0
                ? `已完成 ${report.examCompleted} / ${report.examTotal} 场${report.nextExamName ? `（下场：${report.nextExamName}）` : ''}`
                : '暂未同步考表'}
            </strong>
          </div>
          <div style={{ display: 'flex', justifyContent: 'space-between' }}>
            <span style={{ color: 'var(--muted)' }}>学习通足迹</span>
            <strong>已交 {report.chaoxingSubmitted} 项 · 待办 {report.chaoxingTodo} 项</strong>
          </div>
          <div style={{ display: 'flex', justifyContent: 'space-between' }}>
            <span style={{ color: 'var(--muted)' }}>校园生活足迹</span>
            <strong>
              资料 {report.materialDownloadCount + report.materialPreviewCount} 次 · 取件 {report.parcelsPickedCount} 次
            </strong>
          </div>
        </div>

        {report.topFeatures.length > 0 ? (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
            <div style={{ fontSize: 12.5, fontWeight: 600, color: 'var(--muted)' }}>
              最常使用模块（纯本机统计，绝不上传）
            </div>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
              {report.topFeatures.slice(0, 4).map((f) => (
                <div
                  key={f.key}
                  style={{
                    padding: '8px 10px',
                    borderRadius: 10,
                    background: 'var(--raised)',
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    gap: 8,
                    fontSize: 12.5
                  }}
                >
                  <div>
                    <strong>{f.label}</strong>
                    <span style={{ color: 'var(--muted)', marginLeft: 6 }}>{f.desc}</span>
                  </div>
                  <span style={{ color: 'var(--accent)', fontWeight: 700, flexShrink: 0 }}>{f.sharePct}%</span>
                </div>
              ))}
            </div>
          </div>
        ) : null}

        <div
          style={{
            padding: '12px 14px',
            borderRadius: 14,
            background: 'var(--accent-soft)',
            fontSize: 12.5,
            lineHeight: 1.6,
            color: 'var(--text)'
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: 6, fontWeight: 700, marginBottom: 4 }}>
            <Icon name="sparkles" /> {report.newYearWish}
          </div>
          {report.newYearLines.slice(0, 2).map((line, i) => (
            <div key={i} style={{ color: 'var(--muted)' }}>{line}</div>
          ))}
        </div>

        <div className="sheet-actions">
          <button type="button" className="sheet-btn sheet-btn-primary" onClick={onClose}>
            收好这份学期记忆
          </button>
        </div>
      </div>
    </Modal>
  )
}
