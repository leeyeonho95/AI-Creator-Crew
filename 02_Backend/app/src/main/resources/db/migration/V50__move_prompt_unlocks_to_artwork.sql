-- 프롬프트 열람권 구매 확인 기록을 Artwork 소유로(MSA 6단계, 결정 #36).
--
-- 프롬프트를 보여 줄지는 Artwork 가 정하고, 그 판단에 쓰는 구매 확인 기록도 Artwork 가 갖는다. 구매의 정본은 체인이고
-- (PaidUnlock), Blockchain Service 가 확인한 결과를 여기 사본으로 남긴다. 사용자로 걸렸던 FK 는 V36 이 이미 끊었다.
ALTER TABLE public.prompt_unlocks SET SCHEMA artwork;

-- 구매 확인은 구매자 지갑으로 체인에 묻는다. Artwork 는 user_profiles 를 읽지 않으므로 창작자(회원) 읽기 모델에 지갑을
-- 더한다. 이 뒤의 변경은 Identity 이벤트(스냅샷의 walletAddress)로 온다
ALTER TABLE artwork.creator_profiles ADD COLUMN wallet_address varchar(42);
UPDATE artwork.creator_profiles creator
   SET wallet_address = profile.wallet_address
  FROM public.user_profiles profile
 WHERE profile.user_id = creator.user_id;
