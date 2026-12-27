import { useMemo, useState } from 'react'
import { Icon } from '../icons'
import { PageHeader } from '../components/ui'
import { haptic } from '../haptics'
import type { MapCampusId } from '../campus-map'
import type { ParcelImportControls } from '../android/lib/parcel-import'
import {
  PARCEL_BRANDS,
  SAMPLE_PARCEL_SMS,
  mergeParsedParcels,
  parseParcelText,
  type AfterClassParcelPlan,
  type ParcelItem,
  type ParcelPrefs
} from '../lib/parcels'

type ParcelsPageProps = {
  items: ParcelItem[]
  prefs: ParcelPrefs
  campusId: MapCampusId
  afterClassPlan: AfterClassParcelPlan | null
  importControls: ParcelImportControls
  onChangeItems: (next: ParcelItem[]) => void
  onChangePrefs: (next: ParcelPrefs) => void
  onPickUp?: (item: ParcelItem) => void
  onToast?: (msg: string) => void
  onBack: () => void
}

export function ParcelsPage({
  items,
  prefs,
  campusId,
  afterClassPlan,
  importControls,
  onChangeItems,
  onChangePrefs,
  onPickUp,
  onToast,
  onBack
}: ParcelsPageProps) {
  const [inputText, setInputText] = useState('')
  const [showPicked, setShowPicked] = useState(false)

  const pendingItems = useMemo(() => items.filter((it) => !it.pickedUpAt), [items])
  const pickedItems = useMemo(() => items.filter((it) => Boolean(it.pickedUpAt)), [items])

  const groupedPending = useMemo(() => {
    const map = new Map<string, ParcelItem[]>()
    for (const item of pendingItems) {
      const key = item.stationName || '未标注驿站'
      const list = map.get(key) || []
      list.push(item)
      map.set(key, list)
    }
    return [...map.entries()].map(([station, list]) => ({ station, list }))
  }, [pendingItems])

  function handleParseAndAdd() {
    const raw = inputText.trim()
    if (!raw) {
      onToast?.('请先粘贴快递取件短信或菜鸟通知文本')
      return
    }
    const parsed = parseParcelText(raw, campusId)
    if (!parsed.length) {
      onToast?.('未识别到有效取件码，请确认文本包含取件码')
      return
    }
    const { next, added } = mergeParsedParcels(items, parsed)
    onChangeItems(next)
    setInputText('')
    haptic('light')
    onToast?.(
      added.length
        ? `已识别并入库 ${added.length} 个取件码`
        : '取件码已存在列表中（已自动去重）'
    )
  }

  async function handlePasteClipboard() {
    try {
      const text = await navigator.clipboard.readText()
      if (text && text.trim()) {
        setInputText((prev) => (prev.trim() ? `${prev.trim()}\n${text.trim()}` : text.trim()))
        haptic('light')
      } else {
        onToast?.('剪贴板为空')
      }
    } catch {
      onToast?.('请长按下方输入框手动粘贴取件短信')
    }
  }

  function handleMarkPicked(target: ParcelItem) {
    haptic('light')
    const now = new Date().toISOString()
    const next = items.map((it) => (it.id === target.id ? { ...it, pickedUpAt: now } : it))
    onChangeItems(next)
    onPickUp?.(target)
    onToast?.(`已标记取走 ${target.code}`)
  }

  function handleRemoveItem(id: string) {
    haptic('light')
    onChangeItems(items.filter((it) => it.id !== id))
  }

  function handleClearPicked() {
    haptic('light')
    onChangeItems(pendingItems)
    onToast?.('已清理全部已取记录')
  }

  async function handleCopyCode(code: string) {
    try {
      await navigator.clipboard.writeText(code)
      haptic('light')
      onToast?.(`已复制取件码 ${code}`)
    } catch {
      onToast?.(`取件码：${code}`)
    }
  }

  const autoImportOn = Boolean(importControls?.enabled && importControls?.granted)

  return (
    <div className="page sub-page" style={{ display: 'flex', flexDirection: 'column', gap: 14, paddingBottom: 32 }}>
      <PageHeader
        title="顺路取件码"
        sub={`${pendingItems.length} 件待取 · 纯本地识别`}
        refreshing={Boolean(importControls?.busy)}
        onRefresh={() => {
          if (importControls) {
            haptic('light')
            void importControls.refresh()
            onToast?.('已同步本机待导入取件码')
          }
        }}
        onBack={onBack}
      />

      <div
        className="card"
        style={{
          background: 'rgba(85, 72, 217, 0.09)',
          boxShadow: 'none',
          display: 'flex',
          gap: 10,
          alignItems: 'flex-start',
          padding: '12px 14px',
          borderRadius: 16
        }}
      >
        <span style={{ color: 'var(--accent)', flexShrink: 0, marginTop: 2 }}>
          <Icon name="shield" />
        </span>
        <p style={{ margin: 0, fontSize: 12.5, lineHeight: 1.55, color: 'var(--text)' }}>
          所有取件码均在<strong>本机离线解析</strong>，仅读取菜鸟/淘宝取件通知并剔除验证码与聊天消息，绝不存储通知原文或上传云端，退出账号自动清空。
        </p>
      </div>

      {importControls ? (
        <div className="card" style={{ padding: '16px', display: 'flex', flexDirection: 'column', gap: 14 }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12 }}>
            <div style={{ minWidth: 0 }}>
              <div style={{ fontWeight: 700, fontSize: 15 }}>菜鸟 / 淘宝通知自动识别</div>
              <div style={{ fontSize: 12, color: 'var(--muted)', marginTop: 3, lineHeight: 1.45 }}>
                {autoImportOn
                  ? importControls.connected
                    ? '已开启并连接系统通知服务（仅白名单菜鸟/淘宝）'
                    : '已授权，等待系统恢复监听连接'
                  : importControls.enabled && !importControls.granted
                    ? '尚未在系统设置中勾选「科小喵 · 取件码自动识别」'
                    : '默认关闭；开启后到达取件通知自动提取取件码入库'}
              </div>
            </div>
            <button
              type="button"
              className={`sheet-btn ${importControls.enabled ? 'sheet-btn-cancel' : 'sheet-btn-primary'}`}
              style={{ flex: '0 0 auto', height: 36, padding: '0 14px', fontSize: 13 }}
              disabled={importControls.busy}
              onClick={() => {
                haptic('light')
                void importControls.configure(!importControls.enabled)
              }}
            >
              {importControls.busy ? '处理中…' : importControls.enabled ? '关闭自动识别' : '开启自动识别'}
            </button>
          </div>

          {importControls.enabled && !importControls.granted ? (
            <div className="sheet-actions" style={{ marginTop: 0 }}>
              <button
                type="button"
                className="sheet-btn sheet-btn-primary"
                style={{ height: 38, fontSize: 13 }}
                onClick={() => void importControls.configure(undefined)}
              >
                前往系统设置开启通知使用权
              </button>
            </div>
          ) : null}

          {importControls.error ? (
            <p style={{ margin: 0, fontSize: 12, color: '#ef4444' }}>{importControls.error}</p>
          ) : null}

          <div
            style={{
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center',
              gap: 12,
              paddingTop: 10,
              borderTop: '1px solid var(--line)'
            }}
          >
            <div>
              <div style={{ fontWeight: 600, fontSize: 13.5 }}>下课前 3 分钟顺路置顶提醒</div>
              <div style={{ fontSize: 12, color: 'var(--muted)', marginTop: 2 }}>
                结合下课教学楼与宿舍方向，仅在顺路时推送常驻取件码卡片
              </div>
            </div>
            <button
              type="button"
              className={`sheet-btn ${prefs.autoAfterClassNotify ? 'sheet-btn-primary' : 'sheet-btn-cancel'}`}
              style={{ flex: '0 0 auto', height: 32, minWidth: 64, padding: '0 12px', fontSize: 12.5 }}
              onClick={() => {
                haptic('light')
                onChangePrefs({ ...prefs, autoAfterClassNotify: !prefs.autoAfterClassNotify })
              }}
            >
              {prefs.autoAfterClassNotify ? '已开启' : '已关闭'}
            </button>
          </div>
        </div>
      ) : null}

      {afterClassPlan && afterClassPlan.groups.length > 0 ? (
        <div className="card" style={{ padding: '16px', display: 'flex', flexDirection: 'column', gap: 10 }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <strong style={{ fontSize: 14 }}>下课顺路驿站建议</strong>
            <span style={{ fontSize: 12, color: 'var(--accent)', fontWeight: 600 }}>
              {afterClassPlan.dismissal ? `${afterClassPlan.dismissal.courseName} 下课后` : '当前顺路'}
            </span>
          </div>
          {afterClassPlan.groups.slice(0, 3).map((g) => (
            <div
              key={g.key}
              style={{
                padding: '10px 12px',
                borderRadius: 12,
                background: 'var(--raised)',
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
                gap: 10
              }}
            >
              <div>
                <div style={{ fontWeight: 700, fontSize: 13.5 }}>
                  {g.stationName} {g.isOnTheWay ? '· 顺路' : ''}
                </div>
                <div style={{ fontSize: 12, color: 'var(--muted)', marginTop: 2 }}>
                  取件码：{g.items.map((x) => x.code).join('、')}
                </div>
              </div>
              <span style={{ fontSize: 12, color: 'var(--accent)', fontWeight: 700, flexShrink: 0 }}>
                {g.items.length} 件
              </span>
            </div>
          ))}
        </div>
      ) : null}

      <div className="card" style={{ padding: '16px', display: 'flex', flexDirection: 'column', gap: 12 }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
          <strong style={{ fontSize: 14.5 }}>粘贴短信 / 通知批量识别</strong>
          <button
            type="button"
            className="softbtn"
            style={{ padding: '4px 10px', fontSize: 12 }}
            onClick={() => {
              setInputText(SAMPLE_PARCEL_SMS[0] || '')
              haptic('light')
            }}
          >
            填一条示例
          </button>
        </div>
        <textarea
          value={inputText}
          onChange={(e) => setInputText(e.target.value)}
          rows={3}
          placeholder="粘贴菜鸟、淘宝、顺丰、京东或驿站取件短信，支持一次粘贴多条…"
          style={{
            width: '100%',
            boxSizing: 'border-box',
            borderRadius: 12,
            border: '1px solid var(--line)',
            background: 'var(--raised)',
            color: 'var(--text)',
            padding: '10px 12px',
            fontSize: 13.5,
            lineHeight: 1.5,
            resize: 'vertical'
          }}
        />
        <div className="sheet-actions" style={{ marginTop: 0 }}>
          <button type="button" className="sheet-btn sheet-btn-cancel" onClick={() => void handlePasteClipboard()}>
            <Icon name="copy" /> 粘贴剪贴板
          </button>
          <button type="button" className="sheet-btn sheet-btn-primary" onClick={handleParseAndAdd}>
            <Icon name="plus" /> 识别并加入待取
          </button>
        </div>
      </div>

      {groupedPending.length === 0 ? (
        <div className="card" style={{ textAlign: 'center', padding: '28px 16px', color: 'var(--muted)' }}>
          <div style={{ fontSize: 14.5, fontWeight: 600, color: 'var(--text)' }}>暂无待取包裹</div>
          <div style={{ fontSize: 12.5, marginTop: 6 }}>
            粘贴取件短信或开启上方菜鸟/淘宝自动识别后，取件码会自动按驿站归类。
          </div>
        </div>
      ) : (
        groupedPending.map(({ station, list }) => (
          <div key={station} className="card" style={{ padding: '16px', display: 'flex', flexDirection: 'column', gap: 10 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <strong style={{ fontSize: 14.5 }}>{station}</strong>
              <span style={{ fontSize: 12, color: 'var(--muted)' }}>{list.length} 件待取</span>
            </div>
            {list.map((item) => {
              const brand = PARCEL_BRANDS[item.brand] || PARCEL_BRANDS.other
              return (
                <div
                  key={item.id}
                  style={{
                    padding: '12px',
                    borderRadius: 14,
                    background: 'var(--raised)',
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    gap: 10
                  }}
                >
                  <div style={{ minWidth: 0 }}>
                    <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
                      <button
                        type="button"
                        onClick={() => void handleCopyCode(item.code)}
                        style={{
                          border: 0,
                          background: 'transparent',
                          padding: 0,
                          fontSize: 20,
                          fontWeight: 800,
                          letterSpacing: '0.04em',
                          color: 'var(--text)',
                          cursor: 'pointer'
                        }}
                        title="点击复制取件码"
                      >
                        {item.code}
                      </button>
                      <span
                        style={{
                          fontSize: 11,
                          fontWeight: 700,
                          padding: '2px 7px',
                          borderRadius: 999,
                          background: 'var(--accent-soft)',
                          color: 'var(--accent)'
                        }}
                      >
                        {brand.label}
                      </span>
                    </div>
                    {item.locationHint ? (
                      <div
                        style={{
                          fontSize: 12,
                          color: 'var(--muted)',
                          marginTop: 4,
                          overflow: 'hidden',
                          textOverflow: 'ellipsis',
                          whiteSpace: 'nowrap'
                        }}
                      >
                        {item.locationHint}
                      </div>
                    ) : null}
                  </div>
                  <div style={{ display: 'flex', gap: 6, flexShrink: 0 }}>
                    <button
                      type="button"
                      className="sheet-btn sheet-btn-primary"
                      style={{ flex: '0 0 auto', height: 34, padding: '0 12px', fontSize: 12.5 }}
                      onClick={() => handleMarkPicked(item)}
                    >
                      已取
                    </button>
                    <button
                      type="button"
                      className="sheet-btn sheet-btn-cancel"
                      style={{ flex: '0 0 auto', height: 34, minWidth: 34, padding: '0 10px', fontSize: 12 }}
                      aria-label="删除"
                      onClick={() => handleRemoveItem(item.id)}
                    >
                      ×
                    </button>
                  </div>
                </div>
              )
            })}
          </div>
        ))
      )}

      {pickedItems.length > 0 ? (
        <div className="card" style={{ padding: '16px', display: 'flex', flexDirection: 'column', gap: 10 }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <button
              type="button"
              onClick={() => setShowPicked((v) => !v)}
              style={{
                border: 0,
                background: 'transparent',
                padding: 0,
                color: 'var(--text)',
                fontWeight: 600,
                fontSize: 13.5,
                cursor: 'pointer'
              }}
            >
              {showPicked ? '收起' : '查看'}已取记录（{pickedItems.length}）
            </button>
            <button type="button" className="softbtn" style={{ padding: '4px 10px', fontSize: 12 }} onClick={handleClearPicked}>
              清空已取
            </button>
          </div>
          {showPicked
            ? pickedItems.slice(0, 20).map((item) => (
                <div
                  key={item.id}
                  style={{
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    fontSize: 13,
                    color: 'var(--muted)',
                    padding: '6px 2px',
                    borderTop: '1px solid var(--line)'
                  }}
                >
                  <span>
                    <strong style={{ color: 'var(--text)', marginRight: 8 }}>{item.code}</strong>
                    {item.stationName || '校内驿站'}
                  </span>
                  <button
                    type="button"
                    className="softbtn"
                    style={{ padding: '2px 8px', fontSize: 11.5 }}
                    onClick={() => handleRemoveItem(item.id)}
                  >
                    删除
                  </button>
                </div>
              ))
            : null}
        </div>
      ) : null}
    </div>
  )
}
