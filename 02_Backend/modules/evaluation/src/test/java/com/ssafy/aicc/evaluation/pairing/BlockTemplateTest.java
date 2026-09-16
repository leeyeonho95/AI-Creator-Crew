package com.ssafy.aicc.evaluation.pairing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class BlockTemplateTest {

	@Test
	void alwaysContainsSevenNearTwoMidOneFar() {
		for (int session = 0; session < 200; session++) {
			List<GapBand> bands = BlockTemplate.forBlock("session-" + session, session % 3).bands();

			assertThat(bands).hasSize(10);
			assertThat(bands.stream().filter(band -> band == GapBand.NEAR).count()).isEqualTo(7);
			assertThat(bands.stream().filter(band -> band == GapBand.MID).count()).isEqualTo(2);
			assertThat(bands.stream().filter(band -> band == GapBand.FAR).count()).isEqualTo(1);
		}
	}

	@Test
	void placesFarSlotOnlyBetweenThirdAndNinthPosition() {
		Set<Integer> farIndexes = new HashSet<>();
		for (int session = 0; session < 500; session++) {
			int farIndex = BlockTemplate.forBlock("s" + session, 0).farIndex();
			assertThat(farIndex).isBetween(2, 8);
			farIndexes.add(farIndex);
		}
		// 위치가 고정되면 학습되므로 여러 위치에 흩어져야 한다
		assertThat(farIndexes).hasSizeGreaterThanOrEqualTo(5);
	}

	@Test
	void isDeterministicPerSessionAndBlock() {
		BlockTemplate first = BlockTemplate.forBlock("abc", 4);
		BlockTemplate again = BlockTemplate.forBlock("abc", 4);

		assertThat(again.bands()).isEqualTo(first.bands());
		assertThat(BlockTemplate.bandAtPosition("abc", 43)).isEqualTo(first.bandAt(3));
	}

	@Test
	void differsAcrossSessionsAndBlocks() {
		Set<List<GapBand>> templates = new HashSet<>();
		for (int session = 0; session < 50; session++) {
			templates.add(BlockTemplate.forBlock("s" + session, 0).bands());
		}
		assertThat(templates).hasSizeGreaterThan(10);
		assertThat(BlockTemplate.forBlock("same", 0).bands()).isNotEqualTo(BlockTemplate.forBlock("same", 1).bands());
	}

	@Test
	void rejectsInvalidArguments() {
		assertThatThrownBy(() -> BlockTemplate.forBlock(" ", 0)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> BlockTemplate.forBlock("s", -1)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> BlockTemplate.forBlock("s", 0).bandAt(10)).isInstanceOf(IllegalArgumentException.class);
	}
}
