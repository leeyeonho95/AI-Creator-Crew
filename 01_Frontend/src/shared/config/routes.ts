/* 라우팅 맵. 기능명세서 §5 와 1:1 이다.
 *
 * 경로 문자열을 화면에서 직접 쓰지 않는다.
 * 오타를 컴파일 시점에 잡으려고 여기 모았다.
 */

/** 라우터에 등록하는 패턴. */
export const PATH = {
  /** 랜딩. **로그인 여부와 무관하게 같은 화면이다.**
   *  전에는 이 주소 하나에 랜딩과 갤러리를 걸어 로그인 상태로 갈랐는데,
   *  로그인한 사람은 랜딩을 영영 못 봤고 로고를 눌러도 갈 곳이 없었다 */
  HOME: '/',
  GALLERY: '/gallery',
  LOGIN: '/login',
  SIGNUP: '/signup',

  WORK_DETAIL: '/works/:id',

  PLAY: '/play',
  PLAY_RUN: '/play/run',
  PLAY_DONE: '/play/done',

  GAME_RATING: '/game/rating',
  GAME_PROMPT: '/game/prompt',

  STUDIO: '/studio',
  STUDIO_RESULT: '/studio/result',

  /* 업로드는 **스튜디오 밖이다.**
   *
   * 원래는 `/studio/upload` 로 스튜디오 두 번째 탭이었다. 그런데 스튜디오가
   * 「만드는 곳」과 「올리는 곳」을 겸하면서 무슨 화면인지가 흐려졌고,
   * 밖에서 만든 파일을 올리러 오는 사람도 「스튜디오」를 눌러야 했다.
   *
   * 지금은 갈라져 있다 — 스튜디오는 만들기만, 업로드가 **올리는 창구**다.
   * 분류 확인과 출품도 여기 딸린다. 스튜디오에서 만든 것은 「올리기」를
   * 누르면 `?work=` 를 달고 여기로 넘어온다. */
  UPLOAD: '/upload',
  UPLOAD_REVIEW: '/upload/review',

  /* 랭킹은 두 갈래다. **세는 값이 달라서 화면도 나뉜다.**
       월별  그 달에 받은 표. 달이 바뀌면 0부터 다시 센다
       누적  지금까지 쌓인 레이팅 전부

     **월별이 기본이다.** `/rank` 가 월별이고 누적이 `/rank/total` 이다.
     이번 달에 무슨 일이 벌어지는지가 먼저 보여야 사람이 다시 온다 —
     누적은 한 번 굳으면 잘 안 바뀌어서 매일 볼 이유가 없다.

     ⚠ 팀에서는 이걸 「시즌1·시즌2」라고 부르는데 **화면에는 안 쓴다.**
       시즌은 이미 온체인 용어다 — keccak256(styleId, seasonNo) 로 스타일마다
       순번이 돌고 끝나면 봉인된다(VERIFY_SEASON). 같은 단어를 랭킹 종류에도
       쓰면 /verify 와 섞인다. */
  RANK: '/rank',
  RANK_USERS: '/rank/users',
  RANK_TOTAL: '/rank/total',
  RANK_TOTAL_USERS: '/rank/total/users',

  MENTOR: '/mentor',
  MENTOR_ASK: '/mentor/ask',
  MENTOR_INBOX: '/mentor/inbox',
  /** 내가 보낸 요청. 받은 요청함과 다른 화면이다 — MentorSentPage 주석 참조 */
  MENTOR_SENT: '/mentor/sent',
  MENTOR_THREAD: '/mentor/thread/:id',
  MENTOR_PROFILE: '/mentor/:userId',

  ME: '/me',
  ME_WORKS: '/me/works',
  ME_WORK_REPORT: '/me/works/:id/report',
  ME_WALLET: '/me/wallet',
  ME_SETTINGS: '/me/settings',

  /* **열쇠는 `userId` 다. `handle` 이 아니다.**
     반은 `handle`, 반은 `creator.userId` 를 넣고 있었다. 지금은 서버에
     `GET /api/users/{id}` 가 아예 없어서 둘 다 404 라 차이가 안 보이지만,
     BE 가 만드는 순간 한쪽이 통째로 깨진다. 서버의 다른 곳이 전부 id 를
     쓰므로(`creator.userId`, `/users/me`) 그쪽으로 맞춘다. (2026-09-21) */
  PUBLIC_PROFILE: '/u/:userId',

  VERIFY: '/verify',
  /** 시즌 주기가 달력 월이 아니라 순번이 됐다.
   *  seasonKey = keccak256(styleId, seasonNo). 블록체인 스펙 v8 */
  VERIFY_SEASON: '/verify/:styleSlug/:seasonNo',

  ADMIN: '/admin',
  ADMIN_WORKS: '/admin/works',
  ADMIN_USERS: '/admin/users',
  ADMIN_STYLES: '/admin/styles',
  ADMIN_REWARDS: '/admin/rewards',
} as const

/** 링크를 만들 때 쓴다. 파라미터가 있는 경로만 있다. */
export const to = {
  work: (id: string) => `/works/${id}`,
  /** 로그인 화면으로. 끝나고 돌아올 자리를 들려 보낸다.
   *
   *  **우리 주소만 실어 보낸다.** `/` 로 시작하고 `//` 가 아닌 것만 통과시킨다 —
   *  `//evil.com` 은 브라우저가 다른 사이트로 읽는다. 바깥에서 들어온 값이
   *  섞일 자리라 여기서 한 번 거른다 */
  login: (next?: string) =>
    next && next.startsWith('/') && !next.startsWith('//')
      ? `/login?next=${encodeURIComponent(next)}`
      : '/login',
  mentorProfile: (userId: string) => `/mentor/${userId}`,
  mentorThread: (id: string) => `/mentor/thread/${id}`,
  workReport: (id: string) => `/me/works/${id}/report`,
  /** 상대를 지정해 멘토링을 요청한다. 성적 리포트의 천적에서 바로 넘어온다 */
  /** 상대를 지정해 멘토링을 요청한다. 성적 리포트의 천적에서 바로 넘어온다.
   *  **`to` 는 `userId` 다** — 받는 쪽이 그대로 `GET /mentors/{userId}` 로 쓴다 */
  mentorAsk: (userId: string) => `/mentor/ask?to=${encodeURIComponent(userId)}`,
  publicProfile: (userId: string) => `/u/${userId}`,
  verifySeason: (styleSlug: string, seasonNo: number | string) =>
    `/verify/${styleSlug}/${seasonNo}`,
} as const

/** 네브바. 명세 §5 「네비게이션」 */
interface NavEntry {
  label: string
  path: string
  /** 점이 켜질 범위. 항목의 주소가 둘 이상일 때만 적는다 */
  match?: string
}

/* 순서는 **남의 것 → 내 것** 이다.
 *
 * 앞 넷은 남의 작품을 보고 평가하는 자리, 뒤 셋은 내 작품과 내 실력이다.
 * 처음 온 사람은 갤러리에서 출발해 투표·게임으로 들어오고, 그러다 자기
 * 작품을 내놓을 때 스튜디오·업로드로 간다. 멘토는 그다음이다.
 *
 * 전에는 멘토가 랭킹과 스튜디오 사이에 있었다. 성격이 다른 하나가 가운데
 * 끼어서 「남의 것 / 내 것」 두 덩어리가 안 읽혔다. */
export const SERVICE_NAV: readonly NavEntry[] = [
  { label: '갤러리', path: PATH.GALLERY },
  { label: '투표', path: PATH.PLAY },
  { label: '랭킹', path: PATH.RANK },
  /* 게임은 두 종류(`/game/rating`·`/game/prompt`)라 **주소 하나로는 못 잡는다.**
     `NavLink` 는 `/game/rating` 을 기준으로 보므로 프롬프트 게임에 들어가면
     점이 꺼졌다. 켜질 범위를 따로 적어둔다 */
  { label: '게임', path: PATH.GAME_RATING, match: '/game' },
  { label: '스튜디오', path: PATH.STUDIO },
  { label: '업로드', path: PATH.UPLOAD },
  { label: '멘토', path: PATH.MENTOR },
]

export const ADMIN_NAV = [
  { label: '대시보드', path: PATH.ADMIN },
  { label: '작품 검수', path: PATH.ADMIN_WORKS },
  { label: '유저', path: PATH.ADMIN_USERS },
  { label: '스타일', path: PATH.ADMIN_STYLES },
  { label: '보상', path: PATH.ADMIN_REWARDS },
] as const
