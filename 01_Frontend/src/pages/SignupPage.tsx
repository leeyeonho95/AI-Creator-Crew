import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Field } from '@/shared/ui/Field'
import { Button } from '@/shared/ui/Button'
import { PATH } from '@/shared/config/routes'
import { useNameCheck, useOAuth, useSignup } from '@/features/account/api/auth'
import { SocialAuth } from '@/features/account/ui/SocialAuth'

/* SC-02 회원가입.
 *
 * **마찰을 최소로.** 스타일 취향 같은 건 나중에 묻는다.
 *
 * **지갑은 여기서 요구한다** — 2026-09-14 팀 결정(B안)으로 뒤집혔다. 전에는 "토큰을
 * 실제로 쓰는 시점에 연결한다"였는데, 지갑 없이 되는 일이 둘러보기와 투표뿐이라
 * (작품 등록·스튜디오·멘토링·프롬프트 거래는 전부 본인 서명이 필요하다) 계정을
 * 만들게 해놓고 대부분을 막는 꼴이었다. 차단은 라우터의 WalletRequired 가 한다.
 */

const Schema = z
  .object({
    handle: z
      .string()
      .min(3, '3자 이상')
      .max(20, '20자 이하')
      .regex(/^[a-zA-Z0-9_]+$/, '영문·숫자·언더바만'),
    nickname: z.string().min(2, '2자 이상').max(12, '12자 이하'),
    password: z
      .string()
      .min(8, '8자 이상')
      .regex(/[a-zA-Z]/, '영문을 포함해야 합니다')
      .regex(/[0-9]/, '숫자를 포함해야 합니다'),
    passwordConfirm: z.string(),
    agreeRequired: z.literal(true, { message: '필수 약관에 동의해야 합니다' }),
    agreeOptional: z.boolean(),
  })
  .refine((v) => v.password === v.passwordConfirm, {
    path: ['passwordConfirm'],
    message: '비밀번호가 다릅니다',
  })

type Form = z.infer<typeof Schema>

export default function SignupPage() {
  const navigate = useNavigate()
  const signup = useSignup()
  const oauth = useOAuth()

  const {
    register,
    handleSubmit,
    watch,
    formState: { errors, isValid },
  } = useForm<Form>({
    resolver: zodResolver(Schema),
    mode: 'onChange',
    defaultValues: { agreeOptional: false },
  })

  const handle = useDebounced(watch('handle') ?? '', 500)
  const nickname = useDebounced(watch('nickname') ?? '', 500)

  // Zod 의 .refine 은 객체 전체가 통과한 뒤에만 돈다. 아이디가 비어 있으면
  // 비밀번호 불일치를 영영 안 알려준다. 그래서 이 검사만 따로 본다
  const pw = watch('password') ?? ''
  const pwConfirm = watch('passwordConfirm') ?? ''
  const mismatch = pwConfirm.length > 0 && pw !== pwConfirm

  const idCheck = useNameCheck('id', handle, !errors.handle && handle.length >= 3)
  const nickCheck = useNameCheck('nickname', nickname, !errors.nickname && nickname.length >= 2)

  const duplicated = idCheck.data?.available === false || nickCheck.data?.available === false

  async function onSubmit(v: Form) {
    await signup.mutateAsync({ handle: v.handle, password: v.password, nickname: v.nickname })
    // 가입 즉시 로그인 상태다. **갤러리로 보낸다.**
    // 전에는 업로드로 보냈는데, 아무것도 못 본 사람에게 빈 업로드 폼부터
    // 들이미는 꼴이었다. 명세도 「들어오면 먼저 둘러보고」다
    navigate(PATH.HOME, { replace: true })
  }

  return (
    <div className="mx-auto max-w-sm">
      <h1 className="mb-1 font-display text-3xl text-ink">계정 만들기</h1>
      <p className="mb-8 text-sm text-ink-2">가입하면 토큰 40개를 드립니다</p>

      <form onSubmit={handleSubmit(onSubmit)} className="space-y-5">
        <Field
          label="아이디"
          autoComplete="username"
          error={errors.handle?.message ?? idCheck.data?.reason ?? undefined}
          hint="3~20자 · 영문·숫자·언더바"
          status={<NameStatus available={idCheck.data?.available} loading={idCheck.isFetching} />}
          {...register('handle')}
        />

        <Field
          label="닉네임"
          error={errors.nickname?.message ?? nickCheck.data?.reason ?? undefined}
          hint="2~12자"
          status={
            <NameStatus available={nickCheck.data?.available} loading={nickCheck.isFetching} />
          }
          {...register('nickname')}
        />

        <Field
          label="비밀번호"
          type="password"
          autoComplete="new-password"
          error={errors.password?.message}
          hint="8자 이상 · 영문과 숫자 포함"
          {...register('password')}
        />

        <Field
          label="비밀번호 확인"
          type="password"
          autoComplete="new-password"
          error={errors.passwordConfirm?.message ?? (mismatch ? '비밀번호가 다릅니다' : undefined)}
          {...register('passwordConfirm')}
        />

        <div className="space-y-2 border-t border-line pt-5">
          <Check
            label="[필수] 이용약관과 개인정보 처리방침에 동의합니다"
            {...register('agreeRequired')}
          />
          <Check label="[선택] 새 소식을 받아보겠습니다" {...register('agreeOptional')} />
          {errors.agreeRequired && (
            <p className="text-xs text-accent">{errors.agreeRequired.message}</p>
          )}
        </div>

        {signup.isError && (
          <p className="text-sm text-accent">가입에 실패했습니다. 잠시 후 다시 시도해주세요</p>
        )}

        <Button block type="submit" disabled={!isValid || duplicated || signup.isPending}>
          {signup.isPending ? '만드는 중' : '가입하기'}
        </Button>
      </form>

      <div className="mt-6">
        <SocialAuth
          onPick={(p) =>
            oauth.mutate(p, { onSuccess: () => navigate(PATH.HOME, { replace: true }) })
          }
          disabled={signup.isPending}
          pending={oauth.isPending ? oauth.variables : null}
        />
      </div>

      <p className="mt-6 text-center text-sm text-mute">
        이미 계정이 있나요?{' '}
        <Link to={PATH.LOGIN} className="text-accent underline underline-offset-4">
          로그인
        </Link>
      </p>
    </div>
  )
}

function NameStatus({ available, loading }: { available?: boolean; loading: boolean }) {
  if (loading) return <span className="text-xs text-mute">확인 중</span>
  if (available === true) return <span className="text-xs text-ok">쓸 수 있습니다</span>
  return null
}

function Check({
  label,
  ...rest
}: { label: string } & React.InputHTMLAttributes<HTMLInputElement>) {
  return (
    <label className="flex items-start gap-2 text-sm text-ink-2">
      <input type="checkbox" {...rest} className="mt-0.5 accent-[var(--color-accent)]" />
      <span>{label}</span>
    </label>
  )
}

/** 입력 중 실시간 중복 확인. 매 글자마다 부르면 서버가 죽는다 */
function useDebounced(value: string, ms: number) {
  const [v, setV] = useState(value)
  useEffect(() => {
    const t = setTimeout(() => setV(value), ms)
    return () => clearTimeout(t)
  }, [value, ms])
  return v
}
