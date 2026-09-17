import * as THREE from 'three'
import { createPainter } from './painter'
import { sampleEntrance, ENTRANCE_WALK_START, ENTRANCE_WALK_SECONDS } from './entranceTimeline'
import { logoFraming, logoWalker, smooth, LOGO_WIDTH, LOGO_HEIGHT } from './logoComposition'

let maskSequence = 0
export function mountEntranceScene(host: HTMLElement, onReady: () => void, onError: () => void) {
  const composition = document.createElement('div')
  composition.className = 'entrance-logo-composition'
  composition.style.visibility = 'hidden'
  const maskId = `entrance-person-clean-${++maskSequence}`
  const defs = document.createElementNS('http://www.w3.org/2000/svg', 'svg')
  defs.setAttribute('class', 'entrance-mask-defs')
  defs.innerHTML = `<defs><filter id="${maskId}-soft" x="-20%" y="-20%" width="140%" height="140%"><feGaussianBlur stdDeviation="2.5"/></filter>
    <mask id="${maskId}" maskUnits="userSpaceOnUse" x="0" y="0" width="1324" height="623"><g fill="white" filter="url(#${maskId}-soft)"><rect x="311" y="271" width="103" height="139" rx="4"/><ellipse cx="357" cy="402" rx="64" ry="10"/></g></mask></defs>`
  composition.append(defs)
  const original = new Image()
  original.className = 'entrance-logo-original'
  original.alt = ''
  original.src = '/brand/arkk-logo.png'
  const patch = new Image()
  patch.className = 'entrance-logo-person-patch'
  patch.alt = ''
  patch.src = '/brand/arkk-logo-person-removed-generated.png'
  patch.style.mask = `url(#${maskId})`
  composition.append(original, patch)
  // Keep original type and door intact; generated pixels are restricted to the person.
  const carpetSvg = document.createElementNS('http://www.w3.org/2000/svg', 'svg')
  carpetSvg.setAttribute('viewBox', '0 0 1324 623')
  carpetSvg.setAttribute('class', 'entrance-logo-carpet')
  carpetSvg.innerHTML = `<defs><linearGradient id="${maskId}-velvet" x2="0" y2="1"><stop stop-color="#b82442"/><stop offset="1" stop-color="#e14f67"/></linearGradient></defs>
    <polygon fill="url(#${maskId}-velvet)" stroke="#eebd7e" stroke-width="2"/>
    <g><path fill="#b82b43" stroke="#ebbd7d" stroke-width="1.5"/><ellipse fill="#f37b85" stroke="#ebbd7d" stroke-width="1.5"/></g>`
  const carpet = carpetSvg.querySelector('polygon')!
  const roll = carpetSvg.querySelector('g')!
  const rollBody = roll.querySelector('path')!
  const rollEnd = roll.querySelector('ellipse')!
  composition.append(carpetSvg)
  const shadow = document.createElement('div')
  shadow.className = 'entrance-logo-character-shadow'
  composition.append(shadow)
  const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true })
  renderer.setPixelRatio(Math.min(devicePixelRatio, 1.5))
  renderer.setSize(LOGO_WIDTH, LOGO_HEIGHT, false)
  renderer.setClearColor(0, 0)
  renderer.toneMapping = THREE.ACESFilmicToneMapping
  renderer.toneMappingExposure = 1.1
  renderer.domElement.className = 'entrance-logo-character'
  composition.append(renderer.domElement)
  host.append(composition)
  const scene = new THREE.Scene()
  const camera = new THREE.OrthographicCamera(
    -LOGO_WIDTH / 200,
    LOGO_WIDTH / 200,
    LOGO_HEIGHT / 200,
    -LOGO_HEIGHT / 200,
    0.1,
    80,
  )
  const pitch = (Math.PI * 28) / 180
  camera.position.set(0, Math.sin(pitch) * 20, Math.cos(pitch) * 20)
  camera.lookAt(0, 0, 0)
  scene.add(new THREE.HemisphereLight('#fff7eb', '#b99b80', 2.4))
  const light = new THREE.DirectionalLight('#fff3df', 2.4)
  light.position.set(-4, 8, 5)
  scene.add(light)
  const painter = createPainter()
  const traveler = new THREE.Group()
  traveler.add(painter.root)
  scene.add(traveler)
  const distance = Math.hypot(279 / 100, 208 / 100 / Math.sin(pitch))
  const heading = Math.atan2(279 / 100, -208 / 100 / Math.sin(pitch))
  let width = 1,
    height = 1
  function resize() {
    const box = host.getBoundingClientRect()
    width = box.width
    height = box.height
  }
  const observer = new ResizeObserver(resize)
  observer.observe(host)
  resize()
  let started = performance.now()
  let disposed = false
  function frame() {
    const time = (performance.now() - started) / 1000
    const pose = sampleEntrance(time)
    const view = logoFraming(width, height, pose.zoom)
    const clip = `polygon(0px 0px, ${view.wordmarkEdge}px 0px, ${view.wordmarkEdge}px ${view.footerTop}px, ${view.footerEdge}px ${view.footerTop}px, ${view.footerEdge}px 623px, 0px 623px)`
    original.style.clipPath = clip
    patch.style.clipPath = clip
    composition.style.transform = `translate(${view.x}px, ${view.y}px) scale(${view.scale})`
    const walker = logoWalker(pose.walk)
    traveler.scale.setScalar(walker.scale)
    traveler.position.set(
      (walker.x - LOGO_WIDTH / 2) / 100,
      -0.08 * 0.52 * walker.scale,
      (walker.y - LOGO_HEIGHT / 2) / 100 / Math.sin(pitch),
    )
    traveler.rotation.y = THREE.MathUtils.lerp(0.2, heading, smooth((time - 1.2) / 0.3))
    const period = 0.36
    const step = ((distance / ENTRANCE_WALK_SECONDS) * 0.6 * period) / (2 * walker.scale * 0.52)
    painter.update(
      Math.max(0, time - ENTRANCE_WALK_START) / period,
      time >= ENTRANCE_WALK_START && pose.walk < 1,
      step,
      0.8,
      Math.max(0, time - ENTRANCE_WALK_START) / 0.5,
    )
    renderer.domElement.style.opacity = String(walker.opacity)
    shadow.style.left = `${walker.x}px`
    shadow.style.top = `${walker.y}px`
    shadow.style.transform = `translate(-50%, -50%) scale(${walker.scale})`
    shadow.style.opacity = String(walker.opacity * 0.2)
    const c = pose.carpet
    const left = { x: 22 + 288 * c, y: 545 - 144 * c }
    const right = { x: 165 + 250 * c, y: 586 - 185 * c }
    carpet.setAttribute('points', `22,545 165,586 ${right.x},${right.y} ${left.x},${left.y}`)
    const radius = 13 - c * 9
    rollBody.setAttribute(
      'd',
      `M ${left.x},${left.y - radius} L ${right.x},${right.y - radius} A ${radius * 0.5},${radius} 0 0 1 ${right.x},${right.y + radius} L ${left.x},${left.y + radius} A ${radius * 0.5},${radius} 0 0 1 ${left.x},${left.y - radius}`,
    )
    rollEnd.setAttribute('cx', String(right.x))
    rollEnd.setAttribute('cy', String(right.y))
    rollEnd.setAttribute('rx', String(radius * 0.5))
    rollEnd.setAttribute('ry', String(radius))
    roll.style.opacity = String(1 - smooth((c - 0.9) / 0.1))
    carpetSvg.style.opacity = String(1 - smooth(pose.zoom))
    host.dataset.stage =
      pose.zoom === 1 ? 'logo' : pose.zoom > 0 ? 'zoom' : pose.walk > 0 ? 'walk' : 'unroll'
    renderer.render(scene, camera)
  }
  Promise.all([original.decode(), patch.decode()])
    .then(() => {
      if (disposed) return
      started = performance.now()
      composition.style.visibility = 'visible'
      frame()
      renderer.setAnimationLoop(frame)
      onReady()
    })
    .catch(() => {
      if (!disposed) onError()
    })
  return () => {
    disposed = true
    observer.disconnect()
    renderer.setAnimationLoop(null)
    scene.traverse((object) => {
      if (object instanceof THREE.Mesh) {
        object.geometry.dispose()
        const materials = Array.isArray(object.material) ? object.material : [object.material]
        materials.forEach((material) => material.dispose())
      }
    })
    renderer.dispose()
    composition.remove()
  }
}
