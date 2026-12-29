// Calibrated pitch, court and walkway geometry from the original offline map.
const unitsNorth = 110540,
  unitsEast = (e) => 111320 * Math.cos((e * Math.PI) / 180)
function offset(e, t, i, p) {
  const y = Math.cos(p),
    r = Math.sin(p),
    n = t * y - i * r,
    o = t * r + i * y
  return [+(e[0] + n / unitsEast(e[1])).toFixed(6), +(e[1] + o / unitsNorth).toFixed(6)]
}
function rectangle(e, t, i, p, y, r) {
  const n = p / 2,
    o = y / 2
  return [
    offset(e, t - n, i - o, r),
    offset(e, t + n, i - o, r),
    offset(e, t + n, i + o, r),
    offset(e, t - n, i + o, r),
    offset(e, t - n, i - o, r),
  ]
}
function arc(e, t, i, p, y, r, n, o = 20) {
  const g = []
  for (let c = 0; c <= o; c++) {
    const s = y + ((r - y) * c) / o
    g.push(offset(e, t + Math.cos(s) * p, i + Math.sin(s) * p, n))
  }
  return g
}
function stadium(e, t, i, p, y = 16) {
  const r = []
  for (let n = 0; n <= y; n++) {
    const o = (Math.PI * n) / y
    r.push(offset(e, Math.cos(o) * t, i + Math.sin(o) * t, p))
  }
  for (let n = 0; n <= y; n++) {
    const o = Math.PI + (Math.PI * n) / y
    r.push(offset(e, Math.cos(o) * t, -i + Math.sin(o) * t, p))
  }
  return (r.push(r[0]), r)
}
function pitchBounds(e) {
  if (e.length < 4) return null
  const t = e[0][0] === e[e.length - 1][0] && e[0][1] === e[e.length - 1][1] ? e.length - 1 : e.length
  if (t < 3) return null
  let i = 0,
    p = 0
  for (let M = 0; M < t; M++) ((i += e[M][0]), (p += e[M][1]))
  const y = [i / t, p / t],
    r = unitsEast(y[1])
  let n = -1,
    o = 0
  for (let M = 0; M < t; M++) {
    const T = e[M],
      C = e[(M + 1) % t],
      I = (C[0] - T[0]) * r,
      D = (C[1] - T[1]) * unitsNorth,
      z = Math.hypot(I, D)
    z > n && ((n = z), (o = Math.atan2(D, I)))
  }
  const g = o - Math.PI / 2,
    c = Math.cos(-g),
    s = Math.sin(-g)
  let l = 1 / 0,
    d = -1 / 0,
    m = 1 / 0,
    h = -1 / 0
  for (let M = 0; M < t; M++) {
    const T = (e[M][0] - y[0]) * r,
      C = (e[M][1] - y[1]) * unitsNorth,
      I = T * c - C * s,
      D = T * s + C * c
    ;(I < l && (l = I), I > d && (d = I), D < m && (m = D), D > h && (h = D))
  }
  const u = d - l,
    w = h - m,
    F = (l + d) / 2,
    b = (m + h) / 2,
    j = offset(y, F, b, g)
  return u > w
    ? { center: j, widthM: w, lengthM: u, angleRad: g + Math.PI / 2 }
    : { center: j, widthM: u, lengthM: w, angleRad: g }
}
function markLine(e, t, i) {
  e.push({ type: "Feature", properties: { kind: i }, geometry: { type: "LineString", coordinates: t } })
}
function pitch(e, t, i, p, y, r, n) {
  const o = Math.min(t * 0.88, 68),
    g = Math.min(i * 0.88, 105),
    c = o / 2,
    s = g / 2,
    l = s * 0.86
  n &&
    y.push({
      type: "Feature",
      properties: { kind: "track-pad" },
      geometry: { type: "Polygon", coordinates: [stadium(e, c + 13.5, l, p, 18)] },
    })
  for (const F of [2.4, 5.4, 8.4, 11.4]) markLine(r, stadium(e, c + F, l, p, 18), "track-lane")
  ;(markLine(r, rectangle(e, 0, 0, o, g, p), "pitch-line"),
    markLine(r, [offset(e, -c, 0, p), offset(e, c, 0, p)], "pitch-line"),
    markLine(r, arc(e, 0, 0, Math.min(9.15, o * 0.14), 0, Math.PI * 2, p, 24), "pitch-line"))
  const d = Math.min(40.3, o * 0.6),
    m = Math.min(16.5, g * 0.165),
    h = Math.min(18.3, o * 0.28),
    u = Math.min(5.5, g * 0.058),
    w = Math.min(9.15, o * 0.13)
  for (const F of [-1, 1]) {
    const b = F * s
    ;(markLine(
      r,
      [
        offset(e, -d / 2, b, p),
        offset(e, -d / 2, b - F * m, p),
        offset(e, d / 2, b - F * m, p),
        offset(e, d / 2, b, p),
      ],
      "pitch-line",
    ),
      markLine(
        r,
        [
          offset(e, -h / 2, b, p),
          offset(e, -h / 2, b - F * u, p),
          offset(e, h / 2, b - F * u, p),
          offset(e, h / 2, b, p),
        ],
        "pitch-line",
      ))
    const j = b - F * (m * 0.67),
      M = F === 1 ? Math.PI + 0.62 : 0.62,
      T = F === 1 ? Math.PI * 2 - 0.62 : Math.PI - 0.62
    markLine(r, arc(e, 0, j, w, M, T, p, 14), "pitch-line")
  }
}
function basketball(e, t, i, p, y, r, n, o) {
  const g = p / 2,
    c = y / 2
  ;(n.push({
    type: "Feature",
    properties: { kind: "court-pad" },
    geometry: { type: "Polygon", coordinates: [rectangle(e, t, i, p, y, r)] },
  }),
    markLine(o, rectangle(e, t, i, p, y, r), "court-line"),
    markLine(o, [offset(e, t - g, i, r), offset(e, t + g, i, r)], "court-line"),
    markLine(o, arc(e, t, i, Math.min(1.8, p * 0.13), 0, Math.PI * 2, r, 16), "court-line"))
  const s = p * 0.34,
    l = y * 0.21,
    d = Math.min(p * 0.44, y * 0.24)
  for (const m of [-1, 1]) {
    const h = i + m * c
    markLine(
      o,
      [
        offset(e, t - s / 2, h, r),
        offset(e, t - s / 2, h - m * l, r),
        offset(e, t + s / 2, h - m * l, r),
        offset(e, t + s / 2, h, r),
      ],
      "court-line",
    )
    const u = m === 1 ? Math.PI + 0.18 : 0.18,
      w = m === 1 ? Math.PI * 2 - 0.18 : Math.PI - 0.18
    markLine(o, arc(e, t, h - m * (y * 0.055), d, u, w, r, 14), "court-line")
  }
}
function tennis(e, t, i, p, y, r, n, o) {
  const g = p / 2,
    c = y / 2
  ;(n.push({
    type: "Feature",
    properties: { kind: "court-pad" },
    geometry: { type: "Polygon", coordinates: [rectangle(e, t, i, p, y, r)] },
  }),
    markLine(o, rectangle(e, t, i, p, y, r), "court-line"),
    markLine(o, [offset(e, t - g, i, r), offset(e, t + g, i, r)], "court-line"),
    markLine(o, [offset(e, t - g, i - c * 0.36, r), offset(e, t + g, i - c * 0.36, r)], "court-line"),
    markLine(o, [offset(e, t - g, i + c * 0.36, r), offset(e, t + g, i + c * 0.36, r)], "court-line"))
}
function courts(e, t, i, p, y, r, n) {
  const o = n === "basketball" ? 14.5 : 10.2,
    g = n === "basketball" ? 27 : 21,
    c = 3.2,
    s = Math.max(o, t - 4),
    l = Math.max(g, i - 4),
    d = Math.max(1, Math.min(4, Math.floor((s + c) / (o + c)))),
    m = Math.max(1, Math.min(3, Math.floor((l + c) / (g + c)))),
    h = Math.max(1, Math.min(4, Math.floor((l + c) / (o + c)))),
    u = Math.max(1, Math.min(3, Math.floor((s + c) / (g + c)))),
    w = h * u > d * m,
    F = w ? h : d,
    b = w ? u : m,
    j = w ? p + Math.PI / 2 : p,
    M = F * o + (F - 1) * c,
    T = b * g + (b - 1) * c
  for (let C = 0; C < b; C++)
    for (let I = 0; I < F; I++) {
      const D = -M / 2 + o / 2 + I * (o + c),
        z = -T / 2 + g / 2 + C * (g + c)
      n === "basketball" ? basketball(e, D, z, o, g, j, y, r) : tennis(e, D, z, o, g, j, y, r)
    }
}
function overpass(e) {
  var m
  const t = [],
    i = new Map()
  for (const h of e.roads.features) {
    if (h.geometry.type !== "LineString") continue
    const u = String(((m = h.properties) == null ? void 0 : m.id) || "")
    u.startsWith("w-10331722") && i.set(u, h.geometry.coordinates)
  }
  const p = i.get("w-1033172216") ?? [
      [112.366441, 34.664824],
      [112.366218, 34.664295],
    ],
    y = p[0],
    r = p[p.length - 1],
    n = [+((y[0] + r[0]) / 2).toFixed(6), +((y[1] + r[1]) / 2).toFixed(6)],
    o = (r[0] - y[0]) * unitsEast(n[1]),
    g = (r[1] - y[1]) * unitsNorth,
    c = Math.hypot(o, g),
    s = Math.atan2(g, o) - Math.PI / 2,
    l = 4.2,
    d = (h, u, w, F, b, j, M, T, C) => {
      t.push({
        type: "Feature",
        properties: { kind: M, base: T, height: C },
        geometry: { type: "Polygon", coordinates: [rectangle(h, u, w, F, b, j)] },
      })
    }
  ;(d(n, 0, 0, l, c, s, "overpass-deck", 4.6, 5.5),
    d(n, -1.9200000000000002, 0, 0.36, c, s, "overpass-rail", 5.5, 6.7),
    d(n, l / 2 - 0.18, 0, 0.36, c, s, "overpass-rail", 5.5, 6.7))
  for (const h of [-c * 0.44, 0, c * 0.44]) d(n, 0, h, 1.4, 1.4, s, "overpass-pier", 0, 4.7)
  for (const h of ["w-1033172217", "w-1033172218", "w-1033172219", "w-1033172220"]) {
    const u = i.get(h)
    if (!u || u.length < 2) continue
    const w = u[0],
      F = u[u.length - 1],
      b = [+((w[0] + F[0]) / 2).toFixed(6), +((w[1] + F[1]) / 2).toFixed(6)],
      j = (F[0] - w[0]) * unitsEast(b[1]),
      M = (F[1] - w[1]) * unitsNorth,
      T = Math.hypot(j, M)
    if (T < 2) continue
    const C = Math.atan2(M, j) - Math.PI / 2,
      I = 4,
      D = T / I
    for (let z = 0; z < I; z++) {
      const $ = -T / 2 + D * (z + 0.5),
        Y = +(4.6 - z * (4.6 / I)).toFixed(2),
        W = +Math.max(0, Y - 1.25).toFixed(2)
      d(b, 0, $, 2.4, D + 0.15, C, "overpass-stair", W, Y)
    }
  }
  return t
}
function bridges(e) {
  var p
  const t = []
  for (const y of e.roads.features) {
    if (!((p = y.properties) != null && p.bridge) || y.geometry.type !== "LineString") continue
    const r = y.geometry.coordinates
    if (r.length < 2) continue
    const n = r[0],
      o = r[r.length - 1],
      g = [+((n[0] + o[0]) / 2).toFixed(6), +((n[1] + o[1]) / 2).toFixed(6)],
      c = (o[0] - n[0]) * unitsEast(g[1]),
      s = (o[1] - n[1]) * unitsNorth,
      l = Math.hypot(c, s)
    if (l < 6) continue
    const d = Math.atan2(s, c) - Math.PI / 2,
      m = y.properties.kind === "path" ? 4.2 : 9.2
    t.push({
      type: "Feature",
      properties: { kind: "bridge-deck", base: 1.2, height: 2.2 },
      geometry: { type: "Polygon", coordinates: [rectangle(g, 0, 0, m, l + 2, d)] },
    })
    for (const h of [-1, 1])
      t.push({
        type: "Feature",
        properties: { kind: "bridge-rail", base: 2.2, height: 3.1 },
        geometry: { type: "Polygon", coordinates: [rectangle(g, h * (m / 2 - 0.2), 0, 0.4, l + 2, d)] },
      })
  }
  const i = e.buildings.features.find((y) => y.properties.id === "gongjiao-corridor")
  return (
    i &&
      i.geometry.type === "Polygon" &&
      t.push({
        type: "Feature",
        properties: { kind: "corridor", base: 4.2, height: 8.6 },
        geometry: i.geometry,
      }),
    t
  )
}
const roadNames = {
    kaiyuan: [
      { id: "rl-ky-kaiyuan", name: "开元大道", center: [112.4152, 34.6114], major: !0 },
      { id: "rl-ky-mudan", name: "牡丹大道", center: [112.4235, 34.6089], major: !0 },
      { id: "rl-ky-zhoushan", name: "周山大道", center: [112.4063, 34.6022], major: !0 },
      { id: "rl-ky-guanlin", name: "关林路", center: [112.4162, 34.5958], major: !0 },
      { id: "rl-ky-boxue", name: "博学路", center: [112.4153, 34.6077] },
      { id: "rl-ky-mingde", name: "明德路", center: [112.4198, 34.6042] },
      { id: "rl-ky-rixin", name: "日新路", center: [112.4139, 34.5984] },
      { id: "rl-ky-ziqiang", name: "自强路", center: [112.4083, 34.6041] },
    ],
    xiyuan: [
      { id: "rl-xy-xiyuan", name: "西苑路", center: [112.3676, 34.66435], major: !0 },
      { id: "rl-xy-lianmeng", name: "联盟路", center: [112.3672, 34.65945], major: !0 },
      { id: "rl-xy-zhengzhou", name: "郑州路", center: [112.36475, 34.6656], major: !0 },
      { id: "rl-xy-zhengqing", name: "郑青路", center: [112.3669, 34.66745] },
      { id: "rl-xy-qingdian", name: "青滇路", center: [112.36845, 34.6658] },
      { id: "rl-xy-qiushi", name: "求是路", center: [112.36655, 34.66235] },
      { id: "rl-xy-zhishan", name: "至善路", center: [112.36835, 34.6623] },
      { id: "rl-xy-yulan", name: "玉兰路", center: [112.3681, 34.66325] },
    ],
  },
  sources = new Map()
function campusDetails(e, t) {
  var o, g, c, s, l
  const i = sources.get(e)
  if (i) return i
  const p = [],
    y = []
  for (const d of t.green.features) {
    if (d.geometry.type !== "Polygon") continue
    const m = String(((o = d.properties) == null ? void 0 : o.kind) || "")
    if (m !== "pitch" && m !== "stadium") continue
    const h = d.geometry.coordinates[0],
      u = pitchBounds(h)
    if (!u) continue
    const w = e === "xiyuan" && ((g = d.properties) == null ? void 0 : g.id) === "w-370032526"
    if (m === "pitch" && !w && u.lengthM >= 80 && u.widthM >= 50) {
      const F = e === "xiyuan" && ((c = d.properties) == null ? void 0 : c.id) === "w-370032529"
      pitch(u.center, u.widthM, u.lengthM, u.angleRad, p, y, F)
    } else if (u.lengthM >= 22 && u.widthM >= 14) {
      const F =
        ((s = d.properties) == null ? void 0 : s.id) === "w-1572173721" ||
        ((l = d.properties) == null ? void 0 : l.id) === "w-367038570"
      courts(u.center, u.widthM, u.lengthM, u.angleRad, p, y, F ? "tennis" : "basketball")
    }
  }
  e === "xiyuan" && courts([112.36736, 34.66163], 58, 50, (-18.5 * Math.PI) / 180, p, y, "basketball")
  const r = e === "xiyuan" ? overpass(t) : bridges(t),
    n = {
      sportsPads: { type: "FeatureCollection", features: p },
      sportsLines: { type: "FeatureCollection", features: y },
      elevated: { type: "FeatureCollection", features: r },
      roadLabels: roadNames[e],
    }
  return (sources.set(e, n), n)
}
export { campusDetails }
