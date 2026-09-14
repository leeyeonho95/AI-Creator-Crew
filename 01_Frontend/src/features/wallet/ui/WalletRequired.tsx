import type { ReactNode } from 'react'
import { Button } from '@/shared/ui/Button'
import { METAMASK_DOWNLOAD_URL } from '@/shared/lib/wallet'
import { useWalletInstalled } from '../model/useWalletInstalled'

/* 지갑이 없으면 가입·로그인을 진행시키지 않는다. (B안, 2026-09-14 팀 결정)
 *
 * 아크크에서 지갑 없이 되는 일은 둘러보기와 투표뿐이다. 작품 등록·스튜디오 생성·
 * 멘토링·프롬프트 거래는 전부 유저 본인 서명이 필요해서 기술적으로 불가능하다
 * (WorkRegistry 는 창작자 주소가 0 이면 등록 자체를 거부한다). 계정을 만들게 해놓고
 * 대부분의 기능에서 막는 것보다, 입구에서 한 번 안내하는 쪽이 정직하다.
 *
 * 데스크톱 웹만 대상으로 한다 (2026-09-14 결정). 폰 브라우저에는 확장 프로그램이
 * 없어 이 안내로는 뚫리지 않지만, 모바일은 지원 범위가 아니다.
 *
 * ⚠ 이건 안내일 뿐이다. 지갑 없이 계정이 생기면 안 되는 진짜 보장은 BE 가 가입 시
 *    지갑 주소를 필수로 받아 검증하는 것이다 — API 계약 합의 후 별도 작업.
 */

export function WalletRequired({ children }: { children: ReactNode }) {
  const installed = useWalletInstalled()

  // 판정 전에 안내를 띄우면 설치해 둔 사람에게 한 번 번쩍인다.
  if (installed === null) return null
  if (installed) return <>{children}</>

  return (
    <div className="mx-auto max-w-sm text-center">
      <h1 className="mb-1 text-2xl text-ink">MetaMask가 필요합니다</h1>
      <p className="mb-8 text-sm text-ink-2">
        아크크는 작품 등록과 토큰을 블록체인에 기록합니다. 계정을 만들려면 지갑이 있어야 합니다.
      </p>

      <div className="space-y-3">
        <a href={METAMASK_DOWNLOAD_URL} target="_blank" rel="noreferrer noopener" className="block">
          <Button block>MetaMask 설치하기</Button>
        </a>
        {/* 확장 프로그램은 설치해도 열려 있던 탭에는 주입되지 않는다. 새로고침이 필요하다. */}
        <Button block variant="ghost" onClick={() => window.location.reload()}>
          설치했습니다 · 새로고침
        </Button>
        <p className="text-xs text-mute">설치 후 이 페이지를 새로고침하면 이어서 진행됩니다.</p>
      </div>

      <p className="mt-8 text-xs text-mute">
        지갑 없이도 갤러리 둘러보기와 투표는 로그인 없이 할 수 있습니다.
      </p>
    </div>
  )
}
