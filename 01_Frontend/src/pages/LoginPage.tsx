import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { useForm } from 'react-hook-form'
import { Field } from '@/shared/ui/Field'
import { Button } from '@/shared/ui/Button'
import { PATH } from '@/shared/config/routes'
import { useLogin, useOAuth } from '@/features/account/api/auth'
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
  const login = useLogin()
  const oauth = useOAuth()
  const { register, handleSubmit } = useForm<Form>({ defaultValues: { remember: true } })

  const [failed, setFailed] = useState(false)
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
      navigate(PATH.HOME, { replace: true })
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
        <SocialAuth
          onPick={(p) =>
            oauth.mutate(p, { onSuccess: () => navigate(PATH.HOME, { replace: true }) })
          }
          disabled={login.isPending || locked}
          pending={oauth.isPending ? oauth.variables : null}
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
