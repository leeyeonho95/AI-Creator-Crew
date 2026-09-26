/** 그림 한 장을 base64 로. 못 읽으면 빈 문자열.
 *
 *  고쳐가기가 **기준 그림을 서버로 보낼 때** 쓴다. 그 그림을 고치면 구도가 남는다 —
 *  시드 고정으로는 화풍만 바꿔도 통째로 달라졌다 (2026-09-26 실측).
 *
 *  들어오는 주소가 두 가지다.
 *    `data:image/png;base64,...`  로컬 확인 경로. 앞머리만 떼면 된다
 *    `https://...`                저장소에 올라간 그림. 받아서 옮긴다
 *
 *  ⚠️ **실패해도 던지지 않는다.** 기준 그림을 못 보내면 예전처럼 새로 그리면 되고,
 *     그건 나쁘지만 멈추는 것보다 낫다. 부르는 쪽이 빈 값을 보고 판단한다.
 *
 *  🟡 **배포에서는 이 길을 안 쓴다.** 그림이 MinIO 에 있으니 키만 보내고 05_ML 이
 *     직접 꺼내 온다(`init_key`). 여기는 저장소가 없는 로컬 확인용이다.
 */
export async function toBase64(url: string): Promise<string> {
  if (!url) return ''
  if (url.startsWith('data:')) {
    const i = url.indexOf(',')
    return i < 0 ? '' : url.slice(i + 1)
  }
  try {
    const blob = await fetch(url).then((r) => (r.ok ? r.blob() : null))
    if (!blob) return ''
    return await new Promise<string>((done) => {
      const reader = new FileReader()
      reader.onerror = () => done('')
      reader.onload = () => {
        const s = String(reader.result ?? '')
        const i = s.indexOf(',')
        done(i < 0 ? '' : s.slice(i + 1))
      }
      reader.readAsDataURL(blob)
    })
  } catch {
    return ''
  }
}
