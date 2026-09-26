-- 관리자 검수 결정을 Artwork 소유로(MSA 6단계, 결정 #34).
--
-- 검수 결정과 작품 상태 전이는 한 트랜잭션이어야 한다(갈라지면 "공개는 됐는데 왜 공개됐는지 모르는 작품"이 생긴다).
-- 작품 상태의 주인이 Artwork 이므로 결정 기록도 artwork schema 로 옮긴다. 결정한 관리자(admin_id → users)와 작품
-- (artwork_id → artworks)으로 걸렸던 FK 는 V36·V38 이 이미 끊었다.
ALTER TABLE public.artwork_review_decisions SET SCHEMA artwork;

-- 검수 목록이 창작자 handle 을 보여 준다. Artwork 는 user_profiles 를 읽지 않으므로 창작자 읽기 모델에 handle 을 더한다.
-- 이 뒤의 변경은 Identity 이벤트(스냅샷의 handle)로 온다
ALTER TABLE artwork.creator_profiles ADD COLUMN handle varchar(20);
UPDATE artwork.creator_profiles creator
   SET handle = profile.handle
  FROM public.user_profiles profile
 WHERE profile.user_id = creator.user_id;
