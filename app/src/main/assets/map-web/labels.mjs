import { LabelGrid, labelEntries } from "./layout.mjs"

// Project cached mercator points in the same frame and with the same matrix as the GL buildings.
// Avoid doing a layout read, text measurement or marker allocation during a gesture.
function project(point, m, width, height) {
  const inv = 1 / (m[3] * point.x + m[7] * point.y + m[15])
  if (inv <= 0) return false
  point.px = (1 + (m[0] * point.x + m[4] * point.y + m[12]) * inv) * width * 0.5
  point.py = (1 - (m[1] * point.x + m[5] * point.y + m[13]) * inv) * height * 0.5
  return true
}
const show = (item, visible, dy = 0) => {
  if (visible) {
    const tx = Math.round(item.px * 2) / 2
    const ty = Math.round((item.py + dy) * 2) / 2
    if (item.tx !== tx || item.ty !== ty) {
      item.element.style.transform = "translate3d(" + tx + "px," + ty + "px,0) translate(-50%,-50%)"
      item.tx = tx
      item.ty = ty
    }
  }
  if (item.visible !== visible) {
    item.visible = visible
    item.element.classList.toggle("visible", visible)
    item.element.setAttribute("aria-hidden", String(!visible))
    if (item.element.tagName === "BUTTON") item.element.tabIndex = visible ? 0 : -1
  }
}
export function labelLayer(gl, map, root, data, places, onPick) {
  const entries = labelEntries(data, places)
  const grid = new LabelGrid(32)
  const marker = (name) => {
    const element = document.createElement("div")
    element.className = name
    root.appendChild(element)
    return { element }
  }
  const mercator = (center) => gl.MercatorCoordinate.fromLngLat(center)
  const fragment = document.createDocumentFragment()
  for (const item of entries) {
    const el = document.createElement(item.road ? "span" : "button")
    el.textContent = item.name
    el.className = item.road ? "road" + (item.major ? " major" : "") : "place"
    if (!item.road) {
      el.dataset.category = item.category
      el.type = "button"
      el.onclick = () => onPick(item)
    }
    item.element = el
    const point = mercator(item.center)
    item.x = point.x
    item.y = point.y
    fragment.appendChild(el)
  }
  root.replaceChildren(fragment)
  const user = marker("position")
  const cone = document.createElement("i")
  user.element.appendChild(cone)
  user.element.setAttribute("aria-label", "我的当前位置")
  const pin = marker("pin")
  const title = marker("place selected")
  const measure = () => {
    for (const item of entries) {
      item.halfWidth = item.element.offsetWidth * 0.5 + 5
      item.halfHeight = item.element.offsetHeight * 0.5 + 4
    }
  }
  measure()
  let current = null,
    location = null,
    bearing = null,
    paused = false,
    frame,
    width,
    height,
    selectedId = null
  const layer = {
    id: "campus-labels",
    type: "custom",
    renderingMode: "2d",
    render(context, args) {
      if (!frame || paused) return
      const matrix = args.defaultProjectionData?.mainMatrix ?? args.modelViewProjectionMatrix
      const zoom = map.getZoom()
      const max = zoom < 15.6 ? 8 : zoom < 16.9 ? 13 : 22
      grid.clear()
      if (location) {
        const visible = project(user, matrix, width, height)
        show(user, visible)
        if (visible) {
          grid.add(user.px, user.py, 17, 17, true)
          if (bearing != null) cone.style.transform = "rotate(" + (bearing - map.getBearing()) + "deg)"
        }
      }
      if (current) {
        const visible = project(pin, matrix, width, height)
        show(pin, visible)
        title.px = pin.px
        title.py = pin.py
        show(title, visible, -34)
        if (visible) {
          grid.add(pin.px, pin.py, 15, 15, true)
          grid.add(pin.px, pin.py - 34, title.halfWidth, 20, true)
        }
      }
      let count = 0
      for (let i = 0; i < entries.length; i++) {
        const p = entries[i]
        let visible =
          count < max &&
          zoom >= p.min &&
          zoom < p.max &&
          p.id !== selectedId &&
          project(p, matrix, width, height)
        if (visible) {
          const x = p.px,
            y = p.py,
            w = p.halfWidth,
            h = p.halfHeight
          visible =
            x - w >= frame.left &&
            x + w <= width - frame.right &&
            y - h >= frame.top &&
            y + h <= height - frame.bottom &&
            grid.add(x, y, w, h)
        }
        if (visible) count++
        show(p, visible)
      }
    },
  }
  return {
    layer,
    update(state, padding, selected) {
      frame = {
        ...padding,
        top: Math.max(padding.top, state.labelTop ?? 0),
        bottom: Math.max(padding.bottom, state.labelBottom ?? 0),
      }
      width = root.clientWidth
      height = root.clientHeight
      paused = state.paused
      if ((selected?.id ?? null) !== selectedId) {
        selectedId = selected?.id ?? null
        current = selected
        if (selected) {
          Object.assign(pin, mercator(selected.center))
          title.element.textContent = selected.name
          title.halfWidth = title.element.offsetWidth * 0.5 + 6
        } else {
          show(pin, false)
          show(title, false)
        }
      }
      location = state.focusCoord
      if (location) Object.assign(user, mercator(location))
      else show(user, false)
      bearing = state.heading
      cone.hidden = bearing == null
      root.classList.toggle("paused", paused)
      if (!paused) map.triggerRepaint()
    },
  }
}
