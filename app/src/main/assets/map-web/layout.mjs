import { campusDetails } from "./geometry.mjs"

export const modes = {
  "2d": { pitch: 0, bearing: 0 },
  "2.5d": { pitch: 28, bearing: 0 },
  "3d": { pitch: 56, bearing: -14 },
}
const clamp = (value, low, high) => Math.max(low, Math.min(value, high))
export function viewport(state, width, height) {
  // Compose insets are CSS pixels (dp), including the navigation bar and the measured detail card.
  const top = clamp(state.topPaddingPx + 8, 8, height * 0.42)
  const bottom = clamp(state.bottomPaddingPx + 12, 12, height - top - 64)
  return { top, bottom, left: 8, right: clamp(state.rightPaddingPx, 8, width * 0.25) }
}
export function focusCamera(mode, center, zoom, padding, limit = 18.8) {
  return {
    center,
    padding,
    zoom: Math.min(limit, Math.max(zoom, mode === "3d" ? 17.16 : 16.8)),
    ...modes[mode],
  }
}
const average = (points) => {
  let x = 0,
    y = 0
  for (const p of points) {
    x += p[0]
    y += p[1]
  }
  return [x / points.length, y / points.length]
}
const groups = [
  ["公教区", /^公教\d+教学楼$/, "teaching"],
  ["北院教学区", /^(?:1|9|10|11)号楼$/, "teaching"],
  ["嘉园宿舍区", /^嘉园\d+号楼$/, "dorm"],
  ["菁园宿舍区", /^菁园\d+号楼$/, "dorm"],
  ["乾园宿舍区", /^乾园\d+号楼$/, "dorm"],
  ["学生宿舍区", /^[1-9]号公寓楼$/, "dorm"],
]
export function labelEntries(data, places) {
  const result = []
  const detail = data.campusId === "xiyuan" ? 16.4 : 15.7
  for (const [name, regex, category] of groups) {
    const matching = places.filter((p) => regex.test(p.name))
    if (matching.length)
      result.push({
        name,
        category,
        center: average(matching.map((p) => p.center)),
        group: true,
        min: 0,
        max: detail,
        priority: category === "teaching" ? 99 : 92,
      })
  }
  for (const f of data.green.features) {
    if (f.properties.kind !== "track" && f.properties.id !== "w-370032529") continue
    const ring = f.geometry.coordinates[0]
    result.push({
      name: "操场",
      center: average(ring.slice(0, -1)),
      category: "sports",
      group: true,
      min: 0,
      max: 17.4,
      priority: 94,
    })
  }
  for (const poi of places) {
    const library = poi.category === "library"
    const main = poi.category === "teaching" || poi.category === "dining" || poi.category === "sports"
    result.push({
      ...poi,
      min: library ? 0 : main ? detail : poi.isPoi ? 17.05 : detail + 0.45,
      max: 24,
      priority: library ? 100 : main ? 74 : poi.isPoi ? 40 : 54,
    })
  }
  for (const road of campusDetails(data.campusId, data).roadLabels) {
    result.push({
      ...road,
      road: true,
      min: detail + (road.major ? 0.1 : 0.75),
      max: 24,
      priority: road.major ? 72 : 51,
    })
  }
  return result.sort((a, b) => b.priority - a.priority)
}

// One flat collision buffer for road names, facilities, selection and the position marker.
export class LabelGrid {
  constructor(size) {
    this.rects = new Float32Array(size * 4)
    this.clear()
  }
  clear() {
    this.end = 0
  }
  add(x, y, halfWidth, halfHeight, force = false) {
    const left = x - halfWidth,
      right = x + halfWidth,
      top = y - halfHeight,
      bottom = y + halfHeight
    const b = this.rects
    if (!force)
      for (let i = 0; i < this.end; i += 4) {
        if (left < b[i + 2] && right > b[i] && top < b[i + 3] && bottom > b[i + 1]) return false
      }
    let i = this.end
    if (i === b.length) return false
    b[i++] = left
    b[i++] = top
    b[i++] = right
    b[i++] = bottom
    this.end = i
    return true
  }
}
