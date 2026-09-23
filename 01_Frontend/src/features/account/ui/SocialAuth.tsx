import type { OAuthProvider } from '@/shared/api/schema'

/* 싸피·구글·카카오로 시작하기.
 *
 * 로그인과 가입에서 같은 것을 쓴다. **소셜은 둘을 구분하지 않는다** —
 * 처음이면 계정이 생기고 아니면 로그인이다. 그래서 「로그인」도 「가입」도
 * 아닌 「계속하기」라고 쓴다.
 *
 * 싸피가 맨 위다. 교육생 계정이 이미 있어서 가입 절차 없이 들어온다.
 *
 * 구글·카카오 색은 우리 팔레트를 따르지 않는다. 두 회사가 버튼 색·로고·문구를
 * 가이드라인으로 못 박아둬서 임의로 바꾸면 심사에서 걸린다.
 * 카카오 #FEE500 에 검은 글자, 구글 흰 바탕에 회색 테두리.
 * 싸피는 그런 제약이 없으므로 우리 토큰을 쓴다.
 */

const PROVIDERS: Array<{
  key: OAuthProvider
  label: string
  className: string
  icon: React.ReactNode
}> = [
  {
    key: 'ssafy',
    label: '싸피 계정으로 계속하기',
    className: 'border-ink bg-ink text-bg hover:brightness-110',
    icon: <SsafyMark />,
  },
  {
    key: 'google',
    label: '구글로 계속하기',
    className: 'border-[#dadce0] bg-white text-[#3c4043] hover:bg-[#f7f8f8]',
    icon: <GoogleMark />,
  },
  {
    key: 'kakao',
    label: '카카오로 계속하기',
    className: 'border-[#FEE500] bg-[#FEE500] text-[#191600] hover:brightness-95',
    icon: <KakaoMark />,
  },
]

interface SocialAuthProps {
  onPick: (provider: OAuthProvider) => void
  disabled?: boolean
  pending?: OAuthProvider | null
}

export function SocialAuth({ onPick, disabled, pending }: SocialAuthProps) {
  return (
    <div className="space-y-3">
      {/* 구분선. 「또는」이 가운데 앉는다 */}
      <div className="flex items-center gap-3" aria-hidden="true">
        <span className="h-px flex-1 bg-line" />
        <span className="text-xs uppercase text-ink-2">또는</span>
        <span className="h-px flex-1 bg-line" />
      </div>

      {PROVIDERS.map((p) => (
        <button
          key={p.key}
          type="button"
          onClick={() => onPick(p.key)}
          disabled={disabled || pending !== null}
          className={[
            'flex h-11 w-full items-center justify-center gap-2.5 rounded-sm border',
            'text-sm font-medium transition',
            'focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent',
            'disabled:cursor-not-allowed disabled:opacity-60',
            p.className,
          ].join(' ')}
        >
          {p.icon}
          {pending === p.key ? '연결 중' : p.label}
        </button>
      ))}
    </div>
  )
}

/* 싸피 공식 마크가 아니라 자리표시용 모노그램이다.
 * 팀에서 실제 마크를 받으면 이 함수만 갈아끼운다 */
function SsafyMark() {
  return (
    <svg width="17" height="17" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
      <rect
        x="2.5"
        y="2.5"
        width="19"
        height="19"
        rx="4"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.6"
      />
      <path
        d="M15.2 8.9c-.9-.7-2-1-3.2-1-1.7 0-2.9.7-2.9 1.9 0 1 .8 1.5 2.6 1.9 2.3.5 3.6 1.3 3.6 3.1 0 1.9-1.7 3-4.1 3-1.4 0-2.7-.4-3.6-1.1"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.6"
        strokeLinecap="round"
      />
    </svg>
  )
}

function GoogleMark() {
  return (
    <svg width="17" height="17" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
      <path
        fill="#4285F4"
        d="M22.56 12.25c0-.78-.07-1.53-.2-2.25H12v4.26h5.92c-.26 1.37-1.04 2.53-2.21 3.31v2.77h3.57c2.08-1.92 3.28-4.74 3.28-8.09z"
      />
      <path
        fill="#34A853"
        d="M12 23c2.97 0 5.46-.98 7.28-2.66l-3.57-2.77c-.98.66-2.23 1.06-3.71 1.06-2.86 0-5.29-1.93-6.16-4.53H2.18v2.84C3.99 20.53 7.7 23 12 23z"
      />
      <path
        fill="#FBBC05"
        d="M5.84 14.1c-.22-.66-.35-1.36-.35-2.1s.13-1.44.35-2.1V7.07H2.18A10.98 10.98 0 0 0 1 12c0 1.78.43 3.46 1.18 4.93l3.66-2.83z"
      />
      <path
        fill="#EA4335"
        d="M12 5.38c1.62 0 3.06.56 4.21 1.64l3.15-3.15C17.45 2.09 14.97 1 12 1 7.7 1 3.99 3.47 2.18 7.07l3.66 2.83C6.71 7.31 9.14 5.38 12 5.38z"
      />
    </svg>
  )
}

function KakaoMark() {
  return (
    <svg width="17" height="17" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
      <path
        fill="#191600"
        d="M12 3.5C6.9 3.5 2.75 6.78 2.75 10.82c0 2.55 1.68 4.79 4.22 6.09-.19.68-.68 2.46-.78 2.84-.12.48.18.47.37.34.16-.1 2.45-1.66 3.45-2.34.65.1 1.31.15 1.99.15 5.1 0 9.25-3.28 9.25-7.08S17.1 3.5 12 3.5z"
      />
    </svg>
  )
}
