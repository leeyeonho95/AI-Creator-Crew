import { describe, expect, it } from 'vitest'
import { Box3, Mesh, Vector3 } from 'three'
import { createPainter } from './painter'

describe('chibi painter rig', () => {
  it('has a round head and a deep soft torso rather than a flattened silhouette', () => {
    const painter = createPainter()
    const head = painter.root.getObjectByName('Head')!
    const face = head.children.find((child) => child instanceof Mesh)!
    const faceSize = new Box3().setFromObject(face).getSize(new Vector3())
    expect(faceSize.z / faceSize.x).toBeGreaterThan(0.68)
    const torso = painter.root.getObjectByName('Torso')!
    const body = torso.children.filter((child) => child instanceof Mesh)[1]!
    const bodySize = new Box3().setFromObject(body).getSize(new Vector3())
    expect(bodySize.z / bodySize.x).toBeGreaterThan(0.83)
  })
  it('lets the entrance use gentle upper-body sway independently of quick steps', () => {
    const painter = createPainter()
    painter.update(0.25, true, 0.375, 0.84, 0.1)
    const torso = painter.root.getObjectByName('Torso')!
    const first = torso.rotation.z
    painter.update(0.5, true, 0.375, 0.84, 0.1)
    expect(torso.rotation.z).toBeCloseTo(first, 8)
    expect(Math.abs(first)).toBeGreaterThan(0.01)
  })
  it('uses an oversized head and short mitten arms', () => {
    const painter = createPainter()
    expect(painter.root.getObjectByName('Head')!.scale.x).toBeGreaterThanOrEqual(1.25)
    const shoulder = painter.root.getObjectByName('RightShoulder')!
    const elbow = shoulder.getObjectByName('Elbow')!
    const wrist = elbow.getObjectByName('Wrist')!
    expect(elbow.position.length() + wrist.position.length()).toBeLessThan(0.55)
  })
  it('tilts the brush outward rather than holding it vertically', () => {
    const painter = createPainter()
    const brush = painter.root.getObjectByName('Brush')!
    for (let time = 0; time < 1; time += 0.05) {
      painter.update(time, true)
      painter.root.updateMatrixWorld(true)
      const direction = brush
        .localToWorld(new Vector3(0, 1, 0))
        .sub(brush.getWorldPosition(new Vector3()))
        .normalize()
      expect(direction.x).toBeGreaterThan(0.25)
      expect(direction.y).toBeGreaterThan(0.5)
    }
  })
  it('keeps the chunky trousers separated during the waddle', () => {
    const painter = createPainter()
    for (let time = 0; time < 1; time += 0.05) {
      painter.update(time, true)
      painter.root.updateMatrixWorld(true)
      const left = new Box3().setFromObject(painter.root.getObjectByName('LeftTrouser')!)
      const right = new Box3().setFromObject(painter.root.getObjectByName('RightTrouser')!)
      expect(left.getSize(new Vector3()).x).toBeGreaterThan(0.3)
      expect(left.max.x).toBeLessThan(right.min.x)
    }
  })
  it('waddles side to side while keeping a neutral standing pose', () => {
    const painter = createPainter()
    const torso = painter.root.getObjectByName('Torso')!
    painter.update(0.25, true)
    expect(torso.rotation.z).toBeGreaterThan(0.07)
    painter.update(0.75, true)
    expect(torso.rotation.z).toBeLessThan(-0.07)
    painter.update(0.75, false)
    expect(torso.rotation.z).toBe(0)
    expect(torso.position.x).toBe(0)
  })
  it('gives the face larger round eyes without moving them off the head', () => {
    const painter = createPainter()
    const eye = painter.root.getObjectByName('LeftEye')!
    expect(eye.scale.x).toBeGreaterThanOrEqual(0.09)
    expect(eye.scale.y).toBeGreaterThanOrEqual(0.12)
    expect(eye.position.y).toBeLessThan(0)
  })
  it('uses a single deforming trouser surface instead of visible knee parts', () => {
    const painter = createPainter()
    const trousers = painter.root.getObjectByName('LeftTrouser')
    expect(trousers).toBeInstanceOf(Mesh)
    const surface = trousers as Mesh
    const standing = Array.from(surface.geometry.getAttribute('position').array)
    painter.update(0.25, true)
    expect(Array.from(surface.geometry.getAttribute('position').array)).not.toEqual(standing)
    const knee = painter.root.getObjectByName('Knee')!
    expect(knee.children.filter((part) => part instanceof Mesh)).toHaveLength(0)
  })
  it('keeps facial features attached to the animated head', () => {
    const painter = createPainter()
    const eye = painter.root.getObjectByName('LeftEye')
    expect(eye).toBeDefined()
    const head = painter.root.getObjectByName('Head')!
    expect(eye!.parent).toBe(head)
    painter.update(0.7, true)
    painter.root.updateMatrixWorld(true)
    const local = head.worldToLocal(eye!.getWorldPosition(new Vector3()))
    expect(local.distanceTo(eye!.position)).toBeLessThan(0.00001)
  })
  it('keeps the shortened boots above the ground across the stride', () => {
    const painter = createPainter()
    for (let time = 0; time < 1; time += 0.025) {
      painter.update(time, true)
      painter.root.updateMatrixWorld(true)
      for (const name of ['LeftBoot', 'RightBoot']) {
        const boot = painter.root.getObjectByName(name)
        expect(boot).toBeDefined()
        expect(new Box3().setFromObject(boot!).min.y).toBeGreaterThanOrEqual(-0.002)
      }
    }
  })
})
