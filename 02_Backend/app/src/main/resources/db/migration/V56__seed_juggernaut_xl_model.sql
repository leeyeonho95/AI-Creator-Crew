-- Juggernaut XL 을 모델 목록에 올린다.
--
-- ── 왜 필요한가 ──────────────────────────────────────────────
--
-- `05_ML/generation/registry.py` 에 `juggernaut-xl` 이 들어왔는데(3b37422c, GMS 와 같은 커밋)
-- 화면에는 안 나왔다. **모델 목록의 정본이 05_ML 이 아니라 이 표이기 때문이다.**
-- `StudioModelQueryService` 가 여기서 읽어 그대로 내보내므로, 레지스트리에만 더하면
-- AI 서버는 그 이름을 받아 주지만 사용자가 고를 방법이 없다.
--
-- 값은 `registry.py` 의 `juggernaut-xl` 을 그대로 옮겼다 —
-- price_token 30 · sort_order 15 · resolutions [1024, 1536] · aspects 5종.
--
-- can_edit 은 false 다. 「기준 그림에서 고치기」는 `backend = "gms"` 인 모델만 되고
-- 이 모델은 우리 GPU 가 직접 그린다(V55 의 can_edit 주석 참고).
--
-- ⚠️ **is_active 를 false 로 넣는다.** 두 가지가 다른 뜻이라서다.
--    AI 쪽 isActive = 가중치가 디스크에 있나 / 우리 쪽 is_active = 사용자에게 보일까.
--    이 파인튜닝은 가중치가 fp16 전용 파일명으로만 올라와 있어 sd-server 를
--    `--variant fp16` 으로 띄워야 로드된다. 켜 두었는데 가중치가 없으면 목록에는
--    뜨고 생성만 실패한다 — gms-image 가 GPU 갱신 전에 겪은 그대로다(2026-09-26).
--
--    GPU 서버에서 아래가 juggernaut-xl 을 isActive: true 로 주는 것을 확인한 뒤 켠다.
--      curl -s http://127.0.0.1:8000/models
--
--    켜는 한 줄:
--      UPDATE studio.studio_models SET is_active = true WHERE id = 'juggernaut-xl';
--
-- ⚠️ schema 를 반드시 적는다. V44 가 studio 표를 `studio` schema 로 옮겼다.
INSERT INTO studio.studio_models (id, display_name, price_token, sort_order, is_active, aspects, resolutions, can_edit)
VALUES ('juggernaut-xl', 'Juggernaut XL (사실적 인물)', 30, 15, false,
        ARRAY['1:1', '4:5', '3:2', '16:9', '9:16']::text[], ARRAY[1024, 1536]::integer[], false)
ON CONFLICT (id) DO NOTHING;
