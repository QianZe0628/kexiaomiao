import { campusDetails } from "./geometry.mjs"

const geo = (data) => ({ type: "geojson", data })
const kind = ["get", "kind"]
const isKind = (value) => ["==", kind, value]
const zoom = (...stops) => ["interpolate", ["linear"], ["zoom"], ...stops]
const selected = ["boolean", ["feature-state", "selected"], false]
export const buildingFilter = ["!=", ["get", "id"], "gongjiao-corridor"]

// Only the campus changes sources. Keep the worker tiles, selection and terrain live during a theme change.
export function campusSources(data) {
  const details = campusDetails(data.campusId, data)
  const buildings = data.buildings.features.filter((f) => !f.properties.context)
  const ids = new Set(buildings.map((f) => f.properties.id))
  const roofs = data.roofs.features.filter((f) => ids.has(f.properties.id))
  const features = (items) => ({ ...geo({ type: "FeatureCollection", features: items }), promoteId: "id" })
  return {
    campus: geo(data.campus),
    green: geo(data.green),
    water: geo(data.water),
    surfaces: geo(data.surfaces),
    roads: geo(data.roads),
    sportsPads: geo(details.sportsPads),
    sportsLines: geo(details.sportsLines),
    elevated: geo(details.elevated),
    buildings: features(buildings),
    roofs: features(roofs),
  }
}
export function mapPalette(dark) {
  const tone = (day, night) => (dark ? night : day)
  const layers = []
  const fill = (id, source, color, paint = {}, filter) =>
    layers.push({
      id,
      type: "fill",
      source,
      paint: { "fill-color": color, ...paint },
      ...(filter ? { filter } : {}),
    })
  const line = (id, source, color, width, other = {}, filter) =>
    layers.push({
      id,
      type: "line",
      source,
      layout: { "line-join": "round", "line-cap": "round" },
      paint: { "line-color": color, "line-width": width, ...other },
      ...(filter ? { filter } : {}),
    })
  const ground = tone("#f0eee8", "#101c2a")
  const blue = tone("#78ade6", "#457ab6")
  layers.push({ id: "bg", type: "background", paint: { "background-color": ground } })
  fill("campus-ground", "campus", tone("#f6f4ed", "#192938"))
  line("campus-outline", "campus", tone("#c8c9be", "#405566"), 1.1)
  fill(
    "paved-areas",
    "surfaces",
    [
      "match",
      kind,
      "parking",
      tone("#e6e5df", "#213242"),
      "residential",
      tone("#ece9e1", "#1e2e3e"),
      tone("#ede9df", "#243443"),
    ],
    { "fill-outline-color": tone("#ddd9cf", "#314453") },
    ["!=", kind, "bridge"],
  )

  const clay = tone("#daa798", "#593d43")
  fill("sports-track-pads", "sportsPads", clay, {}, isKind("track-pad"))
  fill("green-areas", "green", [
    "match",
    kind,
    "track",
    clay,
    "pitch",
    tone("#a6cdaa", "#265049"),
    "stadium",
    tone("#d5e1d0", "#273f42"),
    "bleachers",
    tone("#d9ded8", "#304150"),
    "island",
    tone("#b7d6b4", "#28483d"),
    tone("#c4dfbd", "#1e3c36"),
  ])
  fill(
    "sports-court-pads",
    "sportsPads",
    tone("#8dbdbb", "#305565"),
    { "fill-opacity": 0.88 },
    isKind("court-pad"),
  )
  line("sport-outline", "green", tone("#fff", "#70908e"), 0.8, { "line-opacity": 0.65 }, [
    "in",
    kind,
    ["literal", ["track", "pitch", "stadium"]],
  ])
  for (const [feature, start] of [
    ["pitch-line", 15.2],
    ["track-lane", 15.7],
    ["court-line", 16.2],
  ]) {
    line(
      "sports-" + feature,
      "sportsLines",
      tone("#fff", "#aac6c5"),
      zoom(start, 0.55, 18, 1.22),
      { "line-opacity": zoom(start, 0, start + 0.8, tone(0.65, 0.4), 18, tone(0.94, 0.7)) },
      isKind(feature),
    )
  }
  fill("water-areas", "water", tone("#91cdeb", "#123953"))
  line("shoreline", "water", tone("#70b5db", "#366685"), 1.1)
  const roads = [
    ["path", 0.95, 2.8, tone("#faf9f5", "#2a3e50")],
    ["campus", 2.1, 6.8, tone("#ffffff", "#374d60")],
    ["major", 4, 13.5, tone("#ffffff", "#485f76")],
  ]
  // All casings first to keep intersections open.
  for (const casing of [true, false])
    for (const [name, wide, near, paint] of roads) {
      const margin = casing ? (name === "path" ? 0.55 : 1.1) : 0
      line(
        "roads-" + name + (casing ? "-casing" : ""),
        "roads",
        casing ? tone("#d6d5cc", "#172637") : paint,
        zoom(14, wide + margin, 18, near + margin * 1.7),
        {},
        isKind(name),
      )
    }
  line(
    "roads-major-centerline",
    "roads",
    tone("#c4ced1", "#96aec4"),
    zoom(15, 0.6, 18, 1.25),
    { "line-dasharray": [4, 4], "line-opacity": zoom(15, 0, 16.2, 0.55) },
    isKind("major"),
  )
  fill(
    "bridge-decks",
    "surfaces",
    tone("#fdf8ed", "#41566b"),
    { "fill-outline-color": tone("#c7bdad", "#6883a8") },
    isKind("bridge"),
  )
  fill("building-contact-shadow", "buildings", tone("#54615f", "#030c17"), {
    "fill-opacity": tone(0.17, 0.36),
    "fill-translate": [1.5, 2.25],
    "fill-translate-anchor": "viewport",
  })

  const category = ["get", "category"]
  const wall = [
    "match",
    category,
    "teaching",
    tone("#c7d1de", "#354c63"),
    "library",
    tone("#abc8df", "#365774"),
    "dining",
    tone("#e1cdb2", "#544942"),
    "sports",
    tone("#b8d4ca", "#355454"),
    tone("#d4d2cd", "#344556"),
  ]
  const roof = [
    "match",
    category,
    "teaching",
    tone("#e1e7ee", "#485f77"),
    "library",
    tone("#d2e7f5", "#506f8f"),
    "dining",
    tone("#f4e4ce", "#695d53"),
    "sports",
    tone("#dceae1", "#4b6768"),
    tone("#edeae5", "#455768"),
  ]
  const extrude = (id, source, color, filter, visible = true) => {
    const paint = {
      "fill-extrusion-color": color,
      "fill-extrusion-height": ["number", ["get", "height"]],
      "fill-extrusion-vertical-gradient": true,
    }
    if (source !== "buildings") paint["fill-extrusion-base"] = ["number", ["get", "base"]]
    if (!visible) paint["fill-extrusion-opacity"] = 0.001
    layers.push({
      id,
      type: "fill-extrusion",
      source,
      paint,
      layout: { visibility: visible ? "visible" : "none" },
      ...(filter ? { filter } : {}),
    })
  }
  extrude("buildings-hit", "buildings", "#000", buildingFilter, false)
  extrude("buildings-3d", "buildings", ["case", selected, blue, wall], buildingFilter)
  extrude("building-roofs", "roofs", ["case", selected, tone("#a5cbf2", "#659ad1"), roof])
  extrude("elevated-3d", "elevated", [
    "match",
    kind,
    "bridge-deck",
    tone("#eee3d2", "#526983"),
    "bridge-rail",
    tone("#c5b8a6", "#718ca4"),
    "corridor",
    tone("#d8e1ed", "#48607d"),
    tone("#cbd9df", "#5d7791"),
  ])
  line("footprints", "buildings", tone("#959e9c", "#c9e1f2"), zoom(15, 0.5, 18, 1), {
    "line-opacity": tone(0.45, 0.23),
  })
  // Feature state avoids a source re-layout when the selection changes.
  line("selected-halo", "buildings", blue, 8, { "line-blur": 4, "line-opacity": ["case", selected, 0.6, 0] })
  line("selected-outline", "buildings", tone("#0059bb", "#c0dfff"), 1.7, {
    "line-opacity": ["case", selected, 1, 0],
  })
  return {
    sky: {
      "sky-color": tone("#accee6", "#0a1729"),
      "horizon-color": tone("#e9efe9", "#243950"),
      "sky-horizon-blend": 0.56,
      "fog-color": ground,
      "fog-ground-blend": 0.5,
      "horizon-fog-blend": 0.65,
    },
    light: {
      anchor: "viewport",
      color: tone("#fffdf8", "#dcecff"),
      intensity: 0.43,
      position: [1.2, 200, 38],
    },
    layers,
  }
}
const palettes = [mapPalette(false), mapPalette(true)]
export function styleFor(data, dark) {
  return {
    version: 8,
    transition: { duration: 0, delay: 0 },
    sources: campusSources(data),
    ...palettes[+dark],
  }
}
export function repaint(map, dark) {
  const next = palettes[+dark]
  const previous = palettes[+!dark]
  for (const [i, layer] of next.layers.entries()) {
    for (const [key, value] of Object.entries(layer.paint)) {
      if (JSON.stringify(previous.layers[i].paint[key]) !== JSON.stringify(value))
        map.setPaintProperty(layer.id, key, value)
    }
  }
  map.setSky(next.sky)
  map.setLight(next.light)
}
