import { createBrowserRouter } from 'react-router'
import { PATH } from '@/shared/config/routes'
import { ServiceLayout } from './layouts/ServiceLayout'
import { AdminLayout } from './layouts/AdminLayout'
import { FocusLayout } from './layouts/FocusLayout'
import { AdminOnly } from './guards/AdminOnly'
import { LoginRequired } from './guards/LoginRequired'
import { WalletRequired } from '@/features/wallet/ui/WalletRequired'

import NotFoundPage from '@/pages/NotFoundPage'
import LandingPage from '@/pages/LandingPage'
import GalleryPage from '@/pages/GalleryPage'
import LoginPage from '@/pages/LoginPage'
import SignupPage from '@/pages/SignupPage'
import WorkDetailPage from '@/pages/WorkDetailPage'
import PlayStartPage from '@/pages/PlayStartPage'
import PlayRunPage from '@/pages/PlayRunPage'
import PlayDonePage from '@/pages/PlayDonePage'
import GameRatingPage from '@/pages/GameRatingPage'
import GamePromptPage from '@/pages/GamePromptPage'
import StudioCreatePage from '@/pages/StudioCreatePage'
import StudioResultPage from '@/pages/StudioResultPage'
import UploadPage from '@/pages/UploadPage'
import UploadReviewPage from '@/pages/UploadReviewPage'
import RankWorksPage from '@/pages/RankWorksPage'
import RankUsersPage from '@/pages/RankUsersPage'
import RankMonthlyWorksPage from '@/pages/RankMonthlyWorksPage'
import RankMonthlyUsersPage from '@/pages/RankMonthlyUsersPage'
import MentorFindPage from '@/pages/MentorFindPage'
import MentorAskPage from '@/pages/MentorAskPage'
import MentorSentPage from '@/pages/MentorSentPage'
import MentorInboxPage from '@/pages/MentorInboxPage'
import MentorThreadPage from '@/pages/MentorThreadPage'
import MentorProfilePage from '@/pages/MentorProfilePage'
import MyProfilePage from '@/pages/MyProfilePage'
import MyWorksPage from '@/pages/MyWorksPage'
import WorkReportPage from '@/pages/WorkReportPage'
import WalletPage from '@/pages/WalletPage'
import SettingsPage from '@/pages/SettingsPage'
import PublicProfilePage from '@/pages/PublicProfilePage'
import VerifyPage from '@/pages/VerifyPage'
import VerifySeasonPage from '@/pages/VerifySeasonPage'
import AdminDashboardPage from '@/pages/AdminDashboardPage'
import AdminWorksPage from '@/pages/AdminWorksPage'
import AdminUsersPage from '@/pages/AdminUsersPage'
import AdminStylesPage from '@/pages/AdminStylesPage'

/* 기능명세서 §5 라우팅 맵과 1:1 이다.
 *
 * basename 은 Vite 의 base 를 그대로 쓴다.
 *   dev  → /dev/
 *   prod → /
 * 둘이 어긋나면 자산은 뜨는데 라우팅만 안 되는 상태가 된다. */
export const router = createBrowserRouter(
  [
    {
      element: <ServiceLayout />,
      children: [
        // 랜딩과 갤러리는 다른 화면이다. 로그인해도 랜딩은 랜딩이다
        { path: PATH.HOME, element: <LandingPage /> },
        { path: PATH.GALLERY, element: <GalleryPage /> },
        // 지갑이 없으면 계정을 만들지도 로그인하지도 못한다 (B안, 2026-09-14 팀 결정).
        // 둘러보기·투표는 아래 경로들이 그대로 열려 있어 지갑 없이 된다.
        {
          path: PATH.LOGIN,
          element: (
            <WalletRequired>
              <LoginPage />
            </WalletRequired>
          ),
        },
        {
          path: PATH.SIGNUP,
          element: (
            <WalletRequired>
              <SignupPage />
            </WalletRequired>
          ),
        },

        /* 여기서부터는 **계정이 있어야 한다.**
           열려 있는 것은 위의 랜딩·갤러리·로그인·가입과 아래 검증뿐이다.
           네브바 항목은 그대로 두고 누르면 「로그인이 필요합니다」로 받는다 —
           빼버리면 여기에 뭐가 있는지조차 모른다. 이유는 LoginRequired 참조 */
        {
          element: <LoginRequired />,
          children: [
            /* 갤러리에서 그림을 누르면 여기로 온다. 목록까지가 둘러보기고,
               한 점을 파고드는 것(프롬프트·레이팅·창작자)은 그 앞이다 */
            { path: PATH.WORK_DETAIL, element: <WorkDetailPage /> },

            { path: PATH.PLAY, element: <PlayStartPage /> },
            { path: PATH.PLAY_DONE, element: <PlayDonePage /> },

            /* 게임은 시작과 진행이 **한 화면**이라 몰입 레이아웃을 못 쓴다.
               씌웠더니 아직 시작도 안 한 화면에서 네브바가 사라졌다.
               나누려면 /game/rating/run 처럼 라우트를 쪼개야 하는데
               그건 명세 §5 라우팅 맵을 건드리는 일이다 */
            { path: PATH.GAME_RATING, element: <GameRatingPage /> },
            { path: PATH.GAME_PROMPT, element: <GamePromptPage /> },

            { path: PATH.STUDIO, element: <StudioCreatePage /> },
            { path: PATH.STUDIO_RESULT, element: <StudioResultPage /> },
            { path: PATH.UPLOAD, element: <UploadPage /> },
            { path: PATH.UPLOAD_REVIEW, element: <UploadReviewPage /> },

            /* 랭킹은 기간 × 대상 = 네 화면이다. 월별은 그 달에 받은 표,
               누적은 쌓인 레이팅 — 세는 값이 달라서 표의 열까지 바뀐다.
               **월별이 기본 주소(/rank)다.** routes.ts 참조 */
            { path: PATH.RANK, element: <RankMonthlyWorksPage /> },
            { path: PATH.RANK_USERS, element: <RankMonthlyUsersPage /> },
            { path: PATH.RANK_TOTAL, element: <RankWorksPage /> },
            { path: PATH.RANK_TOTAL_USERS, element: <RankUsersPage /> },

            // 정적 경로가 :userId 보다 먼저 잡혀야 한다.
            // React Router 는 구체적인 쪽을 자동으로 우선하지만, 읽는 사람을 위해 순서도 맞춰둔다.
            { path: PATH.MENTOR, element: <MentorFindPage /> },
            { path: PATH.MENTOR_ASK, element: <MentorAskPage /> },
            { path: PATH.MENTOR_INBOX, element: <MentorInboxPage /> },
            { path: PATH.MENTOR_SENT, element: <MentorSentPage /> },
            { path: PATH.MENTOR_THREAD, element: <MentorThreadPage /> },
            { path: PATH.MENTOR_PROFILE, element: <MentorProfilePage /> },

            { path: PATH.ME, element: <MyProfilePage /> },
            { path: PATH.ME_WORKS, element: <MyWorksPage /> },
            { path: PATH.ME_WORK_REPORT, element: <WorkReportPage /> },
            { path: PATH.ME_WALLET, element: <WalletPage /> },
            { path: PATH.ME_SETTINGS, element: <SettingsPage /> },

            { path: PATH.PUBLIC_PROFILE, element: <PublicProfilePage /> },
          ],
        },

        /* 검증은 **안 막는다.** 온체인 결과를 밖에서 확인하라고 만든 주소다 —
           심사위원이든 누구든 계정 없이 열어봐야 증명이 증명이 된다 */
        { path: PATH.VERIFY, element: <VerifyPage /> },
        { path: PATH.VERIFY_SEASON, element: <VerifySeasonPage /> },

        // 공통 컴포넌트 미리보기. 개발 빌드에만 있다.
        // 명세 §5 라우팅 맵에 없는 화면이라 프로덕션에 나가면 안 된다.
        ...(import.meta.env.DEV
          ? [
              {
                path: '/__ui',
                lazy: async () => ({ Component: (await import('@/pages/dev/UiKitPage')).default }),
              },
            ]
          : []),

        { path: '*', element: <NotFoundPage /> },
      ],
    },
    /* 그림만 보고 판단하는 화면. 네브바를 걷어낸다 — 이유는 FocusLayout 참조.
       시작(PLAY)과 결과(PLAY_DONE)는 몰입이 아니라 고르고 읽는 화면이라
       서비스 레이아웃에 그대로 둔다 */
    {
      element: <FocusLayout />,
      children: [
        {
          element: <LoginRequired />,
          children: [{ path: PATH.PLAY_RUN, element: <PlayRunPage /> }],
        },
      ],
    },
    {
      element: (
        <AdminOnly>
          <AdminLayout />
        </AdminOnly>
      ),
      children: [
        { path: PATH.ADMIN, element: <AdminDashboardPage /> },
        { path: PATH.ADMIN_WORKS, element: <AdminWorksPage /> },
        { path: PATH.ADMIN_USERS, element: <AdminUsersPage /> },
        { path: PATH.ADMIN_STYLES, element: <AdminStylesPage /> },
      ],
    },
  ],
  // BASE_URL 은 "/dev/" 처럼 끝에 슬래시가 붙는다. basename 은 안 붙는 형태를 쓴다.
  { basename: import.meta.env.BASE_URL.replace(/\/$/, '') || '/' },
)
