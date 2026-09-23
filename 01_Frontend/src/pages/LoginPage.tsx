import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { useForm } from 'react-hook-form'
import { Field } from '@/shared/ui/Field'
import { Button } from '@/shared/ui/Button'
import { PATH } from '@/shared/config/routes'
import { useLogin, startOAuth, readOAuthReturn } from '@/features/account/api/auth'
import { SocialAuth } from '@/features/account/ui/SocialAuth'

/* SC-03 로그인.
 *
 * 실패 메시지를 필드별로 나누지 않는다. 「아이디가 없습니다」라고 하면
 * 어떤 아이디가 존재하는지 확인하는 데 쓸 수 있다.
 *
 * 5회 실패하면 60초 잠근다. 남은 시간을 state 로 세는 이유는,
 * 렌더 중에 Date.now() 를 보면 시간이 지나도 화면이 안 풀리기 때문이다.
 */

const MAX_FAILS = 5
const LOCK_SECONDS = 60

interface Form {
  handle: string
  password: string
  remember: boolean
}

export default function LoginPage() {
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const login = useLogin()

  /* 어디로 가려다 막혔는지. LoginRequired 가 들려 보낸다.
     **우리 주소만 받는다** — `//evil.com` 은 브라우저가 다른 사이트로 읽는다.
     to.login 이 이미 한 번 걸렀지만 주소창은 누구나 고칠 수 있다 */
  const raw = params.get('next')
  const next = raw && raw.startsWith('/') && !raw.startsWith('//') ? raw : PATH.GALLERY
  const { register, handleSubmit } = useForm<Form>({ defaultValues: { remember: true } })

  const [failed, setFailed] = useState(false)
  /* 제공자에게 갔다 돌아온 결과. **주소창 값은 안내용일 뿐이다** —
     성공이라고 적혀 있어도 로그인 판정은 /users/me 가 한다.
     읽는 즉시 주소에서 지운다. 안 지우면 새로고침마다 또 뜨고
     code·state 가 주소록에 남는다 */
  const [oauthFail] = useState<string | null>(() => {
    const back = readOAuthReturn()
    return back && !back.ok ? (back.reason ?? '알 수 없는 이유') : null
  })
  const [lockLeft, setLockLeft] = useState(0)
  const fails = useRef(0)
  const locked = lockLeft > 0

  useEffect(() => {
    if (lockLeft <= 0) return
    const t = setTimeout(() => setLockLeft((n) => n - 1), 1000)
    return () => clearTimeout(t)
  }, [lockLeft])

  async function onSubmit(v: Form) {
    if (locked) return
    try {
      await login.mutateAsync(v)
      fails.current = 0
      // 막혔던 자리로 되돌려 보낸다. 없으면 갤러리
      navigate(next, { replace: true })
    } catch {
      setFailed(true)
      fails.current += 1
      if (fails.current >= MAX_FAILS) {
        fails.current = 0
        setLockLeft(LOCK_SECONDS)
      }
    }
  }

  return (
    <div className="mx-auto max-w-sm">
      <h1 className="mb-8 font-display text-3xl text-ink">로그인</h1>

      <form onSubmit={handleSubmit(onSubmit)} className="space-y-5">
        <Field label="아이디" autoComplete="username" {...register('handle', { required: true })} />
        <Field
          label="비밀번호"
          type="password"
          autoComplete="current-password"
          {...register('password', { required: true })}
        />

        <label className="flex items-center gap-2 text-sm text-ink-2">
          <input
            type="checkbox"
            {...register('remember')}
            className="accent-[var(--color-accent)]"
          />
          로그인 유지
        </label>

        {/* 필드별로 나누지 않는다. 어느 쪽이 틀렸는지 알려주면 아이디 존재 여부가 샌다 */}
        {locked ? (
          <p role="alert" className="text-sm text-accent">
            여러 번 실패했습니다. {lockLeft}초 후에 다시 시도해주세요
          </p>
        ) : (
          failed && (
            <p role="alert" className="text-sm text-accent">
              아이디 또는 비밀번호가 맞지 않습니다
            </p>
          )
        )}

        <Button block type="submit" disabled={login.isPending || locked}>
          {login.isPending ? '확인 중' : '로그인'}
        </Button>
      </form>

      <div className="mt-6">
        {/* 제공자 쪽에서 막힌 경우. 아이디·비밀번호 실패와 자리를 나눈다 —
            같은 자리에 쓰면 뭘 다시 해야 하는지 헷갈린다 */}
        {oauthFail && (
          <p role="alert" className="mb-4 text-sm text-accent">
            로그인이 완료되지 않았습니다. 다시 시도해주세요
            <span className="ml-1 font-mono text-xs text-mute">({oauthFail})</span>
          </p>
        )}

        <SocialAuth
          onPick={(p) =>
            /* 여기서 페이지가 떠난다. 성공 콜백이 없다 —
               돌아오는 건 서버가 보내는 리다이렉트다 */
            startOAuth(p)
          }
          disabled={login.isPending || locked}
          pending={null}
        />
      </div>

      <p className="mt-6 text-center text-sm text-mute">
        계정이 없나요?{' '}
        <Link to={PATH.SIGNUP} className="text-accent underline underline-offset-4">
          가입하기
        </Link>
      </p>
    </div>
  )
}
