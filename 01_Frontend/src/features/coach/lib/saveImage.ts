/* 만든 그림을 파일로 내려받는다.
 *
 * **`<a download>` 하나로는 안 된다.** 그림은 오브젝트 스토리지에서 오므로
 * 페이지와 오리진이 다르다. 다른 오리진의 리소스에는 브라우저가 `download`
 * 속성을 **무시하고** 새 탭으로 열어버린다 — 사용자는 「저장을 눌렀는데
 * 탭만 열렸다」고 느낀다.
 *
 * 그래서 먼저 `fetch` 로 받아 blob 으로 만든다. blob URL 은 같은 오리진이라
 * `download` 가 먹는다. **CORS 가 막으면** 받을 방법이 없으므로 새 탭으로 열고,
 * 그 사실을 화면이 말할 수 있게 `false` 를 돌려준다.
 */

/** 확장자를 내용에서 정한다. URL 끝을 믿으면 presigned 쿼리가 붙었을 때 틀린다 */
function extOf(type: string): string {
  const sub = type.split('/')[1] ?? 'png'
  return sub === 'jpeg' ? 'jpg' : sub.split('+')[0]!
}

function clickDownload(href: string, name: string) {
  const a = document.createElement('a')
  a.href = href
  a.download = name
  a.rel = 'noopener'
  document.body.appendChild(a)
  a.click()
  a.remove()
}

/**
 * @returns 파일로 받았으면 `true`. 못 받아서 새 탭으로 열었으면 `false`
 */
export async function saveImage(url: string, baseName: string): Promise<boolean> {
  try {
    const res = await fetch(url)
    if (!res.ok) throw new Error(String(res.status))
    const blob = await res.blob()
    const href = URL.createObjectURL(blob)
    clickDownload(href, `${baseName}.${extOf(blob.type)}`)
    /* 바로 거두면 내려받기가 취소되는 브라우저가 있다. 한 박자 뒤에 거둔다 */
    setTimeout(() => URL.revokeObjectURL(href), 1000)
    return true
  } catch {
    window.open(url, '_blank', 'noopener')
    return false
  }
}
