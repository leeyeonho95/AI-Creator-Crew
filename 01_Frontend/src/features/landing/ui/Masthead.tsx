import { Link } from 'react-router'
import { PATH } from '@/shared/config/routes'

/* 제호.
 *
 * 로고 자체가 이미 미술관 입구다 — 아치문이 있고 그 안에서 빛이 쏟아지고
 * 팔레트를 든 사람이 걸어 들어간다. 그래서 따로 연출을 얹지 않는다.
 *
 * ── 폭을 절반으로 ─────────────────────────────────────────
 *
 * 전에는 **화면 폭 끝까지** 키웠다. 「브랜드 사이트가 첫 화면에서 하는 일은
 * 설명이 아니라 이름을 각인시키는 것」이라는 생각이었는데, 1440 화면에서
 * 로고 하나가 660px 을 먹어서 **첫 화면에 작품이 한 점도 없었다.**
 * 작품으로 겨루는 서비스의 첫인상이 그림 없는 화면이었던 셈이다.
 *
 * 지금은 로고와 주장을 **한 줄에 나란히** 놓는다. 로고는 여전히 지면에서
 * 제일 큰 물건이고(512px), 높이는 660 에서 240 으로 줄어서 바로 아래
 * 「이번 주 전시」가 첫 화면 안에 걸린다. 이름과 작품을 함께 본다.
 *
 * 가운데 정렬을 쓰지 않는다 — 양끝으로 밀어야 가로줄이 지면을 나누는
 * 구조로 읽힌다.
 *
 * ── 오른쪽은 글이 아니라 문이다 ───────────────────────────
 *
 * 전에는 「이름을 가리고 매겨진 순위입니다」와 설명 한 문단이 있었다.
 * 맞는 말이고 이 서비스를 한 문장으로 요약하지만, **읽고 끝나는 글**이
 * 지면에서 제일 큰 자리를 차지하고도 아무 데도 안 데려다줬다.
 *
 * 그렇다고 「지금 걸려 있는 것을 보러 가세요」로 바꾸는 것도 답이 아니었다.
 * 여전히 갤러리를 **설명하는 글**이라 한 번 읽어야 누를 수 있다.
 *
 * 그래서 글을 걷고 **문을 놨다.** 로고가 그린 아치를 옆에 한 번 더 세우고
 * 안에서 빛이 올라오게 했다. 읽을 것이 「갤러리 / 들어가기」 두 마디뿐이다.
 *
 * ⚠ 이 설명이 빠지면서 「블라인드」라는 말이 첫 화면에서 사라졌다.
 *   걸음 2(「겨룬다 — 이름도 팔로워도 안 보이는 상태로」)가 받고 있지만
 *   스크롤을 내려야 나온다. 첫 화면에 다시 필요해지면 여기가 아니라
 *   「이번 주 전시」 라벨 옆이 자리다 — 작품을 보면서 읽는 말이라서.
 *
 * ── 위아래 여백 ───────────────────────────────────────────
 *
 * **여백의 대부분은 패딩이 아니라 그림 안에 있었다.** 로고 GIF 가 800×533
 * 인데 그림은 692×322 자리에만 있고 나머지는 투명이었다 — 위 19%, 아래 21%.
 * 512px 폭으로 걸면 위아래로 **아무것도 없는 65px씩**이 생긴다. 패딩을
 * 아무리 줄여도 안 없어지는 여백이었다.
 *
 * 그래서 GIF 를 그림 경계까지 잘랐다(692×322). 세 군데(여기·네브바·몰입
 * 화면)가 같은 파일을 쓰므로 `width`/`height` 를 전부 새 치수로 바꿨고,
 * 네브바 로고는 죽은 여백이 사라진 만큼 `h-9` → `h-6` 으로 낮췄다 —
 * 안 낮추면 글자가 갑자기 1.7배로 커진다.
 *
 * ⚠ GIF 를 다시 만들 일이 생기면 **전체 프레임을 합성한 뒤에 자를 것.**
 *   부분 프레임을 그냥 자르면 잔상이 남는다. disposal=2 도 같이.
 */
export function Masthead() {
  return (
    /* 가운데 맞춤이 아니라 **키를 맞춘다.** 오른쪽이 글이 아니라 문이 되면서
       높이가 로고를 따라가야 한 줄로 읽힌다.

       **한 화면을 통째로 쓴다.** 제호와 전시 줄이 한 화면에 같이 있으니
       둘 다 어중간했다 — 로고는 화면 위쪽에 눌려 있고 걸린 그림은 남은
       높이만 받아서 작았다. 제호에서 한 번, 전시에서 한 번 멈추게 한다.

       `dvh` 를 쓴다. 휴대폰 주소창이 접히고 펴질 때 `vh` 는 안 따라와서
       화면이 덜컥거린다. 6rem 은 네브바와 지면 위쪽 여백 몫이다 — 실측값이다 */
    <header className="grid min-h-[calc(100dvh-6rem)] items-center gap-6 py-2 sm:grid-cols-2 sm:gap-12">
      {/* alt 에 부제까지 넣는다. 이미지가 못 뜨면 여기가 제호를 대신한다 */}
      <img
        src="/brand/arkk-logo.gif"
        alt="아크크 — AI CREATOR CREW"
        width={692}
        height={322}
        className="block w-full max-w-2xl select-none justify-self-center self-center"
        // 첫 화면의 가장 큰 그림이다. 늦게 뜨면 제호가 비어 보인다
        fetchPriority="high"
        decoding="async"
      />

      {/* 문.
          **설명을 안 한다.** 전에는 「이름을 가리고 매겨진 순위입니다」와 설명
          한 문단이 있었고, 그다음엔 「지금 걸려 있는 것을 보러 가세요」였다.
          둘 다 갤러리가 무엇인지 말하는 글이다 — 읽고 나서야 누른다.

          여기서는 말 대신 **모양으로 부른다.** 로고 왼쪽에서 화가가 걸어
          들어가는 아치문을, 오른쪽에 한 번 더 세우고 안에서 빛이 올라오게
          했다. 로고가 그린 문이고 이쪽은 눌리는 문이다.

          손을 올리면 빛이 밝아지고 화살표가 문 쪽으로 간다. 들어가진다는
          말을 글로 안 하고 빛으로 한다.

          ⚠ 둥근 것은 지면에 둘뿐이다 — 이 아치와 걸음의 원판.
            **둘 다 근거가 다르다.** 아치는 로고에서 왔고 원판은 미술관 순번
            표시에서 왔다. 셋째가 생기면 그때는 그냥 둥근 디자인이 된다 */}
      <Link
        to={PATH.GALLERY}
        className="group relative flex min-h-[13rem] flex-col justify-between overflow-hidden border border-line px-7 py-6 transition hover:border-ink-2"
      >
        {/* 문간. **테두리가 있어야 문으로 읽힌다.**
            테두리 없이 빛만 뒀더니 얼룩처럼 보였다. 로고의 아치도 굵은
            갈색 기둥에 안쪽이 밝은 구조다 — 그대로 가져온다.

            오른쪽에 치우쳐 세운다. 가운데 두면 글자 뒤에 깔려서 둘 다 죽는다 */}
        <span
          aria-hidden="true"
          className="pointer-events-none absolute bottom-0 right-[9%] h-[86%] w-[30%] rounded-t-full border-2 border-b-0 border-molding transition-colors duration-300"
          style={{
            backgroundImage:
              'linear-gradient(to top, var(--color-light), color-mix(in srgb, var(--color-light) 45%, transparent) 60%, transparent)',
          }}
        />

        {/* 문에서 바닥으로 쏟아지는 빛. 로고에서 사다리꼴로 퍼지는 그것이다.
            손을 올리면 더 넓게 퍼진다 — 문이 열린 것처럼 */}
        <span
          aria-hidden="true"
          className="pointer-events-none absolute bottom-0 right-[2%] h-8 w-[44%] origin-bottom opacity-60 transition-transform duration-300 group-hover:scale-x-110"
          style={{
            backgroundImage:
              'linear-gradient(to top, color-mix(in srgb, var(--color-light) 70%, transparent), transparent)',
          }}
        />

        <p className="relative text-xs uppercase text-ink-2">갤러리</p>

        {/* 화살표를 뺐다. 문 오른쪽에 두니 **문 바깥을 가리켜서** 시선이
            밖으로 나갔다. 들어가라는 말은 아치와 「들어가기」로 충분하고,
            눌리는 것이라는 신호는 손을 올렸을 때 빛이 퍼지는 것으로 준다 */}
        <p className="relative font-display text-3xl leading-none text-ink sm:text-4xl">들어가기</p>
      </Link>
    </header>
  )
}
