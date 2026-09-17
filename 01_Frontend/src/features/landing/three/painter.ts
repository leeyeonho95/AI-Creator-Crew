import * as THREE from 'three'
import { sampleGait } from './gait'

export function createPainter() {
  const root = new THREE.Group()
  root.name = 'Acrew_Painter'
  const clay = new THREE.MeshStandardMaterial({ color: '#fff0d8', roughness: 0.72 })
  const hat = new THREE.MeshStandardMaterial({ color: '#753f2e', roughness: 0.76 })
  const dark = new THREE.MeshStandardMaterial({ color: '#683726', roughness: 0.52 })
  const wood = new THREE.MeshStandardMaterial({ color: '#dda164', roughness: 0.63 })
  const eyeMaterial = new THREE.MeshStandardMaterial({ color: '#3a160e', roughness: 0.16 })
  const white = new THREE.MeshStandardMaterial({ color: '#fffdf4', roughness: 0.26 })
  const blush = new THREE.MeshStandardMaterial({ color: '#f3a8b5', roughness: 0.9 })
  const pink = new THREE.MeshStandardMaterial({ color: '#e85f83', roughness: 0.38 })
  const metal = new THREE.MeshStandardMaterial({
    color: '#c2ac85',
    metalness: 0.62,
    roughness: 0.32,
  })

  function mesh(
    parent: THREE.Object3D,
    geometry: THREE.BufferGeometry,
    material: THREE.Material,
    position: [number, number, number],
    scale?: [number, number, number],
  ) {
    const part = new THREE.Mesh(geometry, material)
    part.position.set(...position)
    if (scale) part.scale.set(...scale)
    part.castShadow = true
    part.receiveShadow = true
    parent.add(part)
    return part
  }
  function oval(
    parent: THREE.Object3D,
    position: [number, number, number],
    scale: [number, number, number],
    material = clay,
  ) {
    return mesh(parent, new THREE.SphereGeometry(1, 40, 28), material, position, scale)
  }
  function pivot(parent: THREE.Object3D, name: string, position: [number, number, number]) {
    const joint = new THREE.Group()
    joint.name = name
    joint.position.set(...position)
    parent.add(joint)
    return joint
  }
  // A single soft garment follows the hidden joints; no separate knee/elbow shells.
  function garment(
    parent: THREE.Object3D,
    name: string,
    joints: THREE.Object3D[],
    radius: number,
    material: THREE.Material,
  ) {
    const rings = 24
    const sides = 24
    const geometry = new THREE.BufferGeometry()
    const positions = new THREE.BufferAttribute(new Float32Array((rings + 1) * (sides + 1) * 3), 3)
    positions.setUsage(THREE.DynamicDrawUsage)
    geometry.setAttribute('position', positions)
    const indices: number[] = []
    for (let ring = 0; ring < rings; ring++) {
      for (let side = 0; side < sides; side++) {
        const a = ring * (sides + 1) + side
        const b = a + sides + 1
        indices.push(a, b, a + 1, a + 1, b, b + 1)
      }
    }
    geometry.setIndex(indices)
    const surface = mesh(parent, geometry, material, [0, 0, 0])
    surface.name = name
    const reference = name.includes('Sleeve')
      ? new THREE.Vector3(0, 0, 1)
      : new THREE.Vector3(1, 0, 0)
    const normal = new THREE.Vector3()
    const binormal = new THREE.Vector3()
    const offset = new THREE.Vector3()
    const curve = new THREE.CatmullRomCurve3(joints.map(() => new THREE.Vector3()))
    return () => {
      joints.forEach((joint, i) => {
        const point = curve.points[i]!
        parent.worldToLocal(joint.getWorldPosition(point))
      })
      for (let ring = 0; ring <= rings; ring++) {
        const t = ring / rings
        const center = curve.getPoint(t)
        const tangent = curve.getTangent(t).normalize()
        normal.copy(reference).addScaledVector(tangent, -reference.dot(tangent)).normalize()
        binormal.crossVectors(normal, tangent).normalize()
        const width = radius * Math.pow(Math.sin(Math.PI * t), 0.22) * (1 - t * 0.12)
        for (let side = 0; side <= sides; side++) {
          const angle = (side / sides) * Math.PI * 2
          offset.copy(normal).multiplyScalar(Math.cos(angle) * width)
          offset.addScaledVector(binormal, Math.sin(angle) * width).add(center)
          positions.setXYZ(ring * (sides + 1) + side, offset.x, offset.y, offset.z)
        }
      }
      positions.needsUpdate = true
      geometry.computeVertexNormals()
      geometry.computeBoundingSphere()
    }
  }
  const torso = pivot(root, 'Torso', [0, 0, 0])
  torso.scale.z = 1.22
  oval(torso, [0, 0.03, 0], [0.4, 0.18, 0.28], dark)
  oval(torso, [0, 0.36, 0], [0.5, 0.48, 0.35])
  const hem = mesh(torso, new THREE.TorusGeometry(0.405, 0.035, 12, 64), dark, [0, 0.055, 0])
  hem.rotation.x = Math.PI / 2
  hem.scale.y = 0.68
  const head = pivot(torso, 'Head', [0, 1.23, 0])
  head.scale.set(1.28, 1.16, 1.32)
  oval(head, [0, 0, 0], [0.72, 0.56, 0.49])
  oval(head, [-0.71, -0.015, 0], [0.065, 0.095, 0.065])
  oval(head, [0.71, -0.015, 0], [0.065, 0.095, 0.065])
  for (const side of [-1, 1]) {
    const eye = oval(head, [side * 0.245, -0.025, 0.467], [0.09, 0.125, 0.036], eyeMaterial)
    eye.name = side < 0 ? 'LeftEye' : 'RightEye'
    oval(head, [side * 0.245 - 0.021, 0.024, 0.502], [0.024, 0.031, 0.008], white)
    oval(head, [side * 0.245 + 0.023, -0.071, 0.503], [0.011, 0.014, 0.005], white)
    const cheek = oval(head, [side * 0.39, -0.175, 0.386], [0.14, 0.09, 0.025], blush)
    cheek.rotation.y = side * 0.32
    for (let i = 0; i < 3; i++) {
      const shine = oval(
        head,
        [side * 0.39 + (i - 1) * 0.034, -0.175, 0.416 - side * (i - 1) * 0.011],
        [0.008, 0.021, 0.005],
        white,
      )
      shine.rotation.z = -0.25
    }
  }
  const smileCurve = new THREE.QuadraticBezierCurve3(
    new THREE.Vector3(-0.075, -0.16, 0.477),
    new THREE.Vector3(0, -0.27, 0.479),
    new THREE.Vector3(0.075, -0.16, 0.477),
  )
  mesh(head, new THREE.TubeGeometry(smileCurve, 32, 0.018, 10, false), dark, [0, 0, 0])
  oval(head, [-0.075, -0.16, 0.477], [0.018, 0.018, 0.018], dark)
  oval(head, [0.075, -0.16, 0.477], [0.018, 0.018, 0.018], dark)
  const beret = pivot(head, 'Beret', [0.035, 0.46, -0.025])
  beret.rotation.z = -0.22
  oval(beret, [0, 0.09, 0], [0.84, 0.46, 0.63], hat)
  const brim = mesh(beret, new THREE.TorusGeometry(0.66, 0.05, 16, 80), clay, [0, -0.12, 0])
  brim.rotation.x = Math.PI / 2
  brim.scale.y = 0.85
  const nub = mesh(beret, new THREE.CapsuleGeometry(0.06, 0.09, 10, 20), hat, [-0.22, 0.49, 0.01])
  nub.rotation.z = 0.35
  const badge = pivot(beret, 'ACC', [-0.29, -0.01, 0.66])
  badge.scale.setScalar(0.22)
  const letterA = new THREE.Shape()
  letterA.moveTo(0, 0)
  letterA.lineTo(0.28, 1)
  letterA.lineTo(0.54, 1)
  letterA.lineTo(0.83, 0)
  letterA.lineTo(0.6, 0)
  letterA.lineTo(0.52, 0.25)
  letterA.lineTo(0.3, 0.25)
  letterA.lineTo(0.23, 0)
  letterA.closePath()
  const counter = new THREE.Path()
  counter.moveTo(0.34, 0.46)
  counter.lineTo(0.47, 0.46)
  counter.lineTo(0.405, 0.73)
  counter.closePath()
  letterA.holes.push(counter)
  const letterC = new THREE.Shape()
  letterC.absarc(0.45, 0.5, 0.45, Math.PI / 4, Math.PI * 1.75, false)
  letterC.lineTo(0.45 + Math.cos(Math.PI * 1.75) * 0.24, 0.5 + Math.sin(Math.PI * 1.75) * 0.24)
  letterC.absarc(0.45, 0.5, 0.24, Math.PI * 1.75, Math.PI / 4, true)
  letterC.closePath()
  for (const [shape, x] of [
    [letterA, 0],
    [letterC, 0.96],
    [letterC, 1.9],
  ] as const) {
    mesh(
      badge,
      new THREE.ExtrudeGeometry(shape, {
        depth: 0.09,
        bevelEnabled: true,
        bevelSize: 0.065,
        bevelThickness: 0.025,
        bevelSegments: 4,
        steps: 1,
      }),
      clay,
      [x, 0, 0],
    )
  }
  const scarf = pivot(torso, 'Scarf', [0, 0.73, 0])
  const collar = mesh(scarf, new THREE.TorusGeometry(0.245, 0.066, 12, 64), dark, [0, 0, 0])
  collar.rotation.x = Math.PI / 2
  collar.scale.y = 0.72
  oval(scarf, [0.03, -0.015, 0.27], [0.075, 0.068, 0.055], hat)
  const tail1 = oval(scarf, [-0.055, -0.15, 0.31], [0.07, 0.17, 0.028], dark)
  tail1.rotation.z = -0.3
  const tail2 = oval(scarf, [0.08, -0.13, 0.31], [0.055, 0.14, 0.028], dark)
  tail2.rotation.z = 0.3
  for (const side of [-1, 1]) {
    const strap = mesh(torso, new THREE.CapsuleGeometry(0.027, 0.31, 8, 16), dark, [
      side * 0.26,
      0.54,
      0.275,
    ])
    strap.rotation.z = side * 0.12
    oval(torso, [side * 0.28, 0.39, 0.31], [0.043, 0.043, 0.019], wood)
  }
  mesh(torso, new THREE.TorusGeometry(0.13, 0.027, 12, 40, Math.PI), dark, [0, 0.27, 0.35])
  for (const side of [-1, 1]) {
    mesh(torso, new THREE.BoxGeometry(0.055, 0.2, 0.028), dark, [side * 0.13, 0.17, 0.338])
    oval(torso, [side * 0.13, 0.265, 0.356], [0.035, 0.016, 0.02], clay)
  }
  oval(torso, [0.34, 0.21, 0.245], [0.09, 0.12, 0.026], wood)
  const lower = pivot(root, 'ShortLegRig', [0, 0, 0])
  lower.scale.setScalar(0.52)

  function leg(side: number) {
    const hip = pivot(lower, side < 0 ? 'LeftHip' : 'RightHip', [side * 0.38, 0, 0])
    const knee = pivot(hip, 'Knee', [0, -0.45, 0])
    const ankle = pivot(knee, 'Ankle', [0, -0.45, 0])
    const cuff = mesh(ankle, new THREE.CylinderGeometry(0.27, 0.28, 0.075, 32), clay, [0, 0.15, 0])
    cuff.name = 'TrouserCuff'
    const boot = oval(ankle, [0, 0.06, 0.095], [0.36, 0.14, 0.37], dark)
    boot.name = side < 0 ? 'LeftBoot' : 'RightBoot'
    oval(ankle, [side * 0.1, 0.075, 0.16], [0.018, 0.008, 0.046], wood)
    const deform = garment(
      lower,
      side < 0 ? 'LeftTrouser' : 'RightTrouser',
      [hip, knee, ankle],
      0.33,
      dark,
    )
    return { hip, knee, ankle, deform }
  }
  const leftLeg = leg(-1)
  const rightLeg = leg(1)

  function arm(side: number) {
    const shoulder = pivot(torso, side < 0 ? 'LeftShoulder' : 'RightShoulder', [
      side * 0.43,
      0.61,
      0,
    ])
    shoulder.rotation.z = side * 0.2
    const elbow = pivot(shoulder, 'Elbow', [0, -0.27, 0])
    mesh(elbow, new THREE.CylinderGeometry(0.135, 0.135, 0.09, 28), dark, [0, -0.17, 0])
    const wrist = pivot(elbow, 'Wrist', [0, -0.24, 0])
    oval(wrist, [0, -0.015, 0], [0.135, 0.14, 0.125])
    const deform = garment(
      torso,
      side < 0 ? 'LeftSleeve' : 'RightSleeve',
      [shoulder, elbow, wrist],
      0.165,
      clay,
    )
    return { shoulder, elbow, wrist, deform }
  }
  const leftArm = arm(-1)
  const rightArm = arm(1)
  leftArm.elbow.rotation.x = -1.05
  leftArm.shoulder.rotation.z = -0.52
  rightArm.elbow.rotation.x = -0.3
  rightArm.elbow.rotation.z = 0.4
  rightArm.shoulder.rotation.z = 1.7
  const palette = pivot(leftArm.wrist, 'Palette', [-0.15, 0, 0.16])
  palette.scale.setScalar(1.4)
  const shape = new THREE.Shape()
  shape.absellipse(0, 0, 0.28, 0.21, 0, Math.PI * 2, false, 0)
  const hole = new THREE.Path()
  hole.absellipse(0.105, 0.045, 0.045, 0.055, 0, Math.PI * 2, true, 0)
  shape.holes.push(hole)
  mesh(
    palette,
    new THREE.ExtrudeGeometry(shape, {
      depth: 0.025,
      bevelEnabled: true,
      bevelSegments: 3,
      steps: 1,
      bevelSize: 0.015,
      bevelThickness: 0.015,
    }),
    wood,
    [0, 0, 0],
  )
  const paint = ['#ed7898', '#9fae70', '#fff0cf']
  paint.forEach((color, i) => {
    const angle = Math.PI * (0.65 + i * 0.55)
    oval(
      palette,
      [Math.cos(angle) * 0.18, Math.sin(angle) * 0.13, 0.047],
      [0.065, 0.055, 0.02],
      new THREE.MeshStandardMaterial({ color, roughness: 0.35 }),
    )
  })
  const brush = pivot(rightArm.wrist, 'Brush', [0, 0, 0])
  brush.rotation.x = 0.3
  brush.rotation.z = -2.52
  mesh(brush, new THREE.CylinderGeometry(0.035, 0.025, 0.55, 24), dark, [0, 0.16, 0])
  mesh(brush, new THREE.CylinderGeometry(0.085, 0.065, 0.18, 32), wood, [0, 0.52, 0])
  for (const y of [0.435, 0.605]) {
    const ring = mesh(
      brush,
      new THREE.TorusGeometry(y < 0.5 ? 0.066 : 0.085, 0.012, 10, 32),
      metal,
      [0, y, 0],
    )
    ring.rotation.x = Math.PI / 2
  }
  const bristles = [
    new THREE.Vector2(0, 0),
    new THREE.Vector2(0.075, 0.035),
    new THREE.Vector2(0.13, 0.14),
    new THREE.Vector2(0.105, 0.26),
    new THREE.Vector2(0.045, 0.38),
    new THREE.Vector2(0.005, 0.48),
    new THREE.Vector2(0, 0.49),
  ]
  mesh(brush, new THREE.LatheGeometry(bristles, 40), clay, [0, 0.61, 0])
  const paintTip = bristles
    .slice(3)
    .map((point) => new THREE.Vector2(point.x + 0.003, point.y - 0.26))
  mesh(brush, new THREE.LatheGeometry(paintTip, 40), pink, [0, 0.87, 0])

  function update(
    time: number,
    walking: boolean,
    stepLength = 0.16,
    hipHeight = 0.94,
    swayTime = time,
  ) {
    const pose = sampleGait(time, walking, stepLength, hipHeight)
    const beat = swayTime * Math.PI * 2
    const sway = walking ? Math.sin(beat) : 0
    root.position.y = pose.hipY * 0.52
    // Keep the leg rig level: only the soft upper body rocks over the planted feet.
    torso.position.x = sway * 0.025
    torso.rotation.y = -pose.twist
    torso.rotation.z = sway * 0.09
    head.rotation.y = pose.twist * 0.4
    head.rotation.z = walking ? -Math.sin(beat - 0.35) * 0.035 : 0
    beret.rotation.z = -0.22 + (walking ? Math.sin(beat - 0.65) * 0.018 : 0)
    for (const [joints, angles] of [
      [leftLeg, pose.left],
      [rightLeg, pose.right],
    ] as const) {
      joints.hip.rotation.x = angles.hip
      joints.knee.rotation.x = angles.knee
      joints.ankle.rotation.x = angles.ankle
    }
    leftArm.shoulder.rotation.x = sway * 0.12
    rightArm.shoulder.rotation.x = -sway * 0.08
    leftArm.shoulder.rotation.z = -0.52 + sway * 0.035
    rightArm.shoulder.rotation.z = 1.7 - sway * 0.025
    brush.rotation.z = -2.52 + (walking ? Math.sin(beat - 0.4) * 0.035 : 0)
    root.updateMatrixWorld(true)
    leftLeg.deform()
    rightLeg.deform()
    leftArm.deform()
    rightArm.deform()
  }
  update(0, false)
  return { root, update }
}
