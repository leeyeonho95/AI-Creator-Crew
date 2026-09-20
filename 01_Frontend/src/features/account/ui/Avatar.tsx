/** 프로필 사진. 없으면 닉네임 첫 글자를 둔다.
 *
 *  빈 원을 두면 이미지가 안 뜬 것처럼 보인다. 글자가 있으면 「없는 게 정상」
 *  으로 읽힌다. 장식이라 스크린 리더에서는 숨긴다. */
export function Avatar({
  src,
  name,
  size = 'md',
}: {
  src: string | null
  name: string
  /** sm 은 목록 한 줄용. 랭킹처럼 스무 명이 세로로 서는 자리다 */
  size?: 'sm' | 'md' | 'lg'
}) {
  const box = { sm: 'size-10 text-sm', md: 'size-14 text-lg', lg: 'size-20 text-2xl' }[size]

  if (src) {
    return (
      <img src={src} alt="" className={`${box} shrink-0 rounded-full bg-sunken object-cover`} />
    )
  }
  return (
    <div
      className={`${box} flex shrink-0 items-center justify-center rounded-full bg-sunken text-ink-2`}
      aria-hidden="true"
    >
      {name.slice(0, 1)}
    </div>
  )
}
