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
  size?: 'md' | 'lg'
}) {
  const box = size === 'lg' ? 'size-20 text-2xl' : 'size-14 text-lg'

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
