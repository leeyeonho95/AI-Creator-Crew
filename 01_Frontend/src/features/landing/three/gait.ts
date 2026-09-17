function solveLeg(phase: number, hipY: number, walking: boolean, stepLength: number) {
  const swing = phase >= 0.6
  const travel = swing ? (phase - 0.6) / 0.4 : phase / 0.6
  const footZ = walking
    ? swing
      ? -stepLength + 2 * stepLength * travel
      : stepLength - 2 * stepLength * travel
    : 0
  const footY = 0.08 + (walking && swing ? 0.12 * Math.sin(Math.PI * travel) : 0)
  const down = hipY - footY
  const distance = Math.min(0.8999, Math.hypot(down, footZ))
  const bend = Math.acos(distance / 0.9)
  const hip = -Math.atan2(footZ, down) - bend
  const knee = 2 * bend
  return { hip, knee, ankle: -hip - knee, footY, footZ }
}

export function sampleGait(time: number, walking: boolean, stepLength = 0.16, hipHeight = 0.94) {
  const phase = ((time % 1) + 1) % 1
  const bounce = walking ? -0.012 * (1 - Math.cos(phase * Math.PI * 4)) : 0
  const hipY = hipHeight + bounce
  return {
    hipY,
    bounce,
    twist: walking ? Math.sin(phase * Math.PI * 2) * 0.055 : 0,
    left: solveLeg(phase, hipY, walking, stepLength),
    right: solveLeg((phase + 0.5) % 1, hipY, walking, stepLength),
  }
}
