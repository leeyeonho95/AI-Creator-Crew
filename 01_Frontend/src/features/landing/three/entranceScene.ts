import { sampleEntrance } from './entranceTimeline'
import { smooth } from './logoComposition'
import { ASSET } from '@/shared/config/asset'

const LOGO_RATIO = 623 / 1324

type SceneRect = { top: number; left: number; width: number; height: number }

function lerp(from: number, to: number, amount: number) {
  return from + (to - from) * amount
}

function image(className: string, src: string) {
  const element = new Image()
  element.className = className
  element.alt = ''
  element.src = src
  element.draggable = false
  return element
}

export function mountEntranceScene(host: HTMLElement, onReady: () => void, onError: () => void) {
  const scene = document.createElement('div')
  scene.className = 'entrance-transition-scene'
  scene.style.visibility = 'hidden'

  const logo = image('entrance-transition-logo', `${ASSET}brand/arkk-logo.webp`)
  const carpet = document.createElement('div')
  carpet.className = 'entrance-transition-carpet'
  const door = image('entrance-transition-door', `${ASSET}brand/door-3d.webp`)
  const doorGlow = document.createElement('div')
  doorGlow.className = 'entrance-transition-door-glow'

  const mascot = document.createElement('div')
  mascot.className = 'entrance-transition-mascot'
  const frontLeft = image(
    'entrance-transition-mascot-frame',
    `${ASSET}brand/entrance-mascot-front-left.webp`,
  )
  const frontRight = image(
    'entrance-transition-mascot-frame',
    `${ASSET}brand/entrance-mascot-front-right.webp`,
  )
  const backLeft = image(
    'entrance-transition-mascot-frame',
    `${ASSET}brand/entrance-mascot-back-left.webp`,
  )
  const backRight = image(
    'entrance-transition-mascot-frame',
    `${ASSET}brand/entrance-mascot-back-right.webp`,
  )
  mascot.append(frontLeft, frontRight, backLeft, backRight)

  const lightWash = document.createElement('div')
  lightWash.className = 'entrance-light-wash'
  scene.append(logo, carpet, doorGlow, door, mascot, lightWash)
  host.append(scene)

  let width = 1
  let height = 1
  let targetDoor: SceneRect = { top: 120, left: 600, width: 420, height: 420 }

  function resize() {
    const hostRect = host.getBoundingClientRect()
    width = Math.max(hostRect.width, 1)
    height = Math.max(hostRect.height, 1)
    const target = document.querySelector<HTMLElement>('[data-entrance-door-target]')
    const rect = target?.getBoundingClientRect()
    const fallbackSize = Math.min(width * 0.44, height * 0.68)
    targetDoor = rect
      ? {
          top: rect.top - hostRect.top,
          left: rect.left - hostRect.left,
          width: rect.width,
          height: rect.height,
        }
      : {
          top: height * 0.14,
          left: width * 0.5 - fallbackSize / 2,
          width: fallbackSize,
          height: fallbackSize,
        }
  }

  const observer = new ResizeObserver(resize)
  observer.observe(host)
  resize()

  let started = performance.now()
  let frameId = 0
  let disposed = false

  function frame() {
    const time = (performance.now() - started) / 1000
    const pose = sampleEntrance(time)
    const doorReveal = smooth(pose.doorReveal)
    const turn = smooth(pose.turn)
    const walk = smooth(pose.walk)
    const light = smooth(pose.light)

    const logoWidth = Math.min(width * 0.72, 760)
    const logoHeight = logoWidth * LOGO_RATIO
    const logoStartX = (width - logoWidth) / 2
    const logoStartY = (height - logoHeight) / 2
    logo.style.width = `${logoWidth}px`
    logo.style.left = `${logoStartX}px`
    logo.style.top = `${logoStartY}px`
    logo.style.transform = 'none'
    logo.style.clipPath = 'none'
    logo.style.opacity = String(1 - doorReveal)

    const doorRect = targetDoor
    for (const element of [door, doorGlow]) {
      element.style.top = `${doorRect.top}px`
      element.style.left = `${doorRect.left}px`
      element.style.width = `${doorRect.width}px`
      element.style.height = `${doorRect.height}px`
    }
    door.style.opacity = String(doorReveal)
    doorGlow.style.opacity = String((0.18 + light * 0.82) * doorReveal)

    const carpetStartY = targetDoor.top + targetDoor.height * 0.92
    const carpetStartLeft = targetDoor.left + targetDoor.width * 0.22
    const carpetStartRight = targetDoor.left + targetDoor.width * 0.78
    carpet.style.inset = '0'
    carpet.style.width = 'auto'
    carpet.style.height = 'auto'
    carpet.style.clipPath = `polygon(${carpetStartLeft}px ${carpetStartY}px, ${carpetStartRight}px ${carpetStartY}px, ${width * 0.9}px ${height}px, ${width * 0.1}px ${height}px)`
    carpet.style.opacity = String(pose.carpet * (1 - light * 0.5))

    const startWidth = Math.min(260, width * 0.3, height * 0.35)
    const endWidth = Math.max(58, targetDoor.width * 0.19)
    const mascotWidth = lerp(startWidth, endWidth, walk)
    const startX = width / 2
    const startFeetY = height * 0.92
    const endX = targetDoor.left + targetDoor.width / 2
    const endFeetY = targetDoor.top + targetDoor.height * 0.91
    mascot.style.left = `${lerp(startX, endX, walk)}px`
    mascot.style.top = `${lerp(startFeetY, endFeetY, walk)}px`
    mascot.style.width = `${mascotWidth}px`
    mascot.style.opacity = String(pose.mascot * (1 - smooth((pose.walk - 0.87) / 0.13)))
    const turnAngle = turn < 0.5 ? turn * 180 : (turn - 1) * 180
    mascot.style.transform = `translate(-50%, -100%) rotateY(${turnAngle}deg)`

    const step = Math.floor(Math.max(0, time - 4.55) / 0.24) % 2
    const showingBack = pose.turn >= 0.5
    frontLeft.style.opacity = String(!showingBack && step === 0 ? 1 : 0)
    frontRight.style.opacity = String(!showingBack && step === 1 ? 1 : 0)
    backLeft.style.opacity = String(showingBack && step === 0 ? 1 : 0)
    backRight.style.opacity = String(showingBack && step === 1 ? 1 : 0)

    lightWash.style.opacity = String(smooth((pose.light - 0.48) / 0.52))
    host.dataset.stage =
      pose.walk > 0
        ? 'walk'
        : pose.turn > 0
          ? 'turn'
          : pose.mascot > 0
            ? 'mascot'
            : pose.doorReveal > 0
              ? 'door'
              : 'logo'

    frameId = requestAnimationFrame(frame)
  }

  Promise.all(
    [logo, door, frontLeft, frontRight, backLeft, backRight].map((asset) => asset.decode()),
  )
    .then(() => {
      if (disposed) return
      started = performance.now()
      scene.style.visibility = 'visible'
      frame()
      onReady()
    })
    .catch(() => {
      if (!disposed) onError()
    })

  return () => {
    disposed = true
    observer.disconnect()
    cancelAnimationFrame(frameId)
    scene.remove()
  }
}
