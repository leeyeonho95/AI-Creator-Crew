import { useState } from 'react'
import { ASSET } from '@/shared/config/asset'
import { slug } from '../lib/optionSample'

/* 선택지 보기 이미지 한 장.
 *
 * **처음 고를 때(`TurnCard`)와 만든 뒤 고칠 때(`ReviseCard`)가 같아야 한다.**
 * 한쪽에만 그림이 있으면 같은 선택지가 화면마다 달라 보인다.
 */

/** **없으면 사라진다.** 선택지가 늘거나 파일을 아직 안 넣었을 때 깨진 이미지
 *  아이콘이 뜨면 칩이 오히려 더 읽기 어려워진다. `onError` 로 숨기면 글자만
 *  남은 모습으로 돌아간다 — 그게 안전한 실패다.
 *
 *  ⚠️ `ASSET` 을 붙인다. 절대경로를 박으면 개발에서는 멀쩡하고 **배포에서만**
 *     깨진다 (`shared/config/asset.ts`, `asset.test.ts` 가 막고 있다). */
export function OptionSample({ axis, term, alt }: { axis: string; term: string; alt: string }) {
  const [gone, setGone] = useState(false)
  if (gone) return null
  return (
    <img
      src={`${ASSET}coach/samples/${axis}/${slug(term)}.webp`}
      alt={alt}
      loading="lazy"
      onError={() => setGone(true)}
      /* **고정 크기다.** `w-full` 로 두면 칩 너비를 따라가서, 낱말이 긴 칩만
         그림이 커진다 — 나란히 놓인 보기들이 서로 다른 크기가 된다 */
      className="block size-14 shrink-0 rounded-[4px] bg-sunken object-cover"
    />
  )
}
