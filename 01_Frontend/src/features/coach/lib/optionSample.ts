/* 선택지 보기 이미지 — 경로 규칙.
 *
 * 컴포넌트(`ui/OptionSample.tsx`)와 갈라 둔다. 한 파일에 상수와 컴포넌트를
 * 같이 두면 fast refresh 가 안 걸린다 (`react(only-export-components)`).
 *
 * 규격과 파일 이름은 `01_Frontend/public/coach/samples/README.md` 다.
 */

/** `golden hour` -> `golden-hour`.
 *
 *  ⚠️ **서버와 같은 규칙이어야 한다.** `05_ML/tools/import_samples.py` 와
 *     `build_samples_plan.py` 의 `slug()` 가 이 규칙으로 파일 이름을 짓는다.
 *     한쪽만 바꾸면 이미지를 조용히 못 찾는다 */
export const slug = (t: string) =>
  t
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')

/** 보기 이미지를 둔 기준.
 *
 *  **이름만 보고 못 고르는 것들에만 둔다.** 「빛줄기」·「하이키」·「접사」·「향수 어린」은
 *  글자만 있으면 아는 사람만 쓸 수 있고, 그러면 가이드가 초보를 못 돕는다.
 *
 *  2026-09-22 현재 **57장.** 화풍 9 · 배경 8 · 조명 9 · 시간대 4 · 거리 7 ·
 *  높이 5 · 색감 5 · 자세 10.
 *
 *  **개수는 넣지 않는다** — 「하나」·「둘」·「셋」은 그림으로 보여줄 것이 없다.
 *  표정 5장은 준비 중이다. **파일이 생기기 전에 여기 이름을 더하지 않는다** —
 *  그림 없이 격자로 칸만 맞추면 다른 축과 모양이 달라 보인다.
 *  축을 늘리려면 여기에 이름을 더하고 그 폴더에 파일을 넣는다 — 파일이 없는
 *  동안에도 화면은 안 깨진다 (`OptionSample` 이 `onError` 로 숨긴다). */
const WITH_SAMPLES = new Set([
  'style',
  'environment',
  'lighting',
  'time_of_day',
  'pose',
  'composition_shot',
  'composition_angle',
  'mood',
])

/** 이 기준에 보기 이미지가 붙나. **칸 맞추기를 이 값으로 가른다** —
 *  그림이 있으면 격자로 너비를 맞추고, 없으면 낱말 길이대로 흐르게 둔다 */
export const hasSample = (axis: string) => WITH_SAMPLES.has(axis)
