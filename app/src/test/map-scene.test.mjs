import assert from "node:assert/strict"
import test from "node:test"
import { readFileSync } from "node:fs"
import {campusSources, mapPalette, repaint} from "../main/assets/map-web/style.mjs"
import {LabelGrid, viewport, labelEntries, focusCamera} from "../main/assets/map-web/layout.mjs"

test("light and night share layer topology; paint updates never reset the style",()=>{
  const ids=dark=>mapPalette(dark).layers.map(l=>l.id)
  assert.deepEqual(ids(false),ids(true))
  const changed=[]
  repaint({setPaintProperty(id){changed.push(id)},setSky(){},setLight(){}},true)
  for (const id of ["water-areas","roads-major","bg","buildings-3d"])assert.ok(changed.includes(id))
})
test("measured insets and camera pitch survive selection",()=>{
  const inset=viewport({bottomPaddingPx:336, topPaddingPx:90,rightPaddingPx:68},360,760)
  assert.equal(inset.bottom,348)
  for(const [mode,pitch] of [["2d",0],["2.5d",28],["3d",56]]){
    const camera=focusCamera(mode,[0,0],14,inset,16.2)
    assert.equal(camera.pitch,pitch)
    assert.equal(camera.zoom,16.2)
  }
  const h=viewport({bottomPaddingPx:320,topPaddingPx:96,rightPaddingPx:50},480,320)
  assert.ok(h.top+h.bottom<=256)
})
test("label collision buffer resets without allocation",()=>{
  const grid=new LabelGrid(3)
  assert.ok(grid.add(40,40,28,12))
  assert.equal(grid.add(80,40,25,12),false)
  assert.ok(grid.add(90,120,22,14))
  const memory=grid.rects
  grid.clear()
  assert.equal(memory,grid.rects)
  assert.ok(grid.add(80,40,25,12))
})
for(const [id,lines,elevated] of [["kaiyuan",259,67],["xiyuan",114,22]]){
  test(id+" keeps calibrated geometry and overview labels",()=>{
    const data=JSON.parse(readFileSync(new URL("../main/assets/map/"+id+"-campus.json",import.meta.url),"utf8"))
    const sources=campusSources(data)
    assert.equal(sources.sportsLines.data.features.length,lines)
    assert.equal(sources.elevated.data.features.length,elevated)
    const places=sources.buildings.data.features.map(f=>f.properties).filter(p=>p.name)
    const entries=labelEntries(data,places)
    const overview=entries.filter(p=>p.min<=14.6&&p.max>14.6)
    for(const category of ["library","teaching","sports","dorm"])assert.ok(overview.some(p=>p.category===category))
    assert.equal(overview.some(p=>p.road),false)
    assert.ok(entries.some(p=>p.road&&p.min>15))
  })
}
