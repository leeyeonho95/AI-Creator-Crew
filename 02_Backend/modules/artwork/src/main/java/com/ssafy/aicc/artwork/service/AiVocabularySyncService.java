package com.ssafy.aicc.artwork.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.ssafy.aicc.artwork.client.AiAnalysisClient;
import com.ssafy.aicc.artwork.client.AiVocabularyResponse;
import com.ssafy.aicc.artwork.domain.Tag;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.repository.TagRepository;

@Service
@ConditionalOnProperty(prefix = "aicc.ai", name = "enabled", havingValue = "true")
public class AiVocabularySyncService {

	private static final Set<TagCategory> TAXONOMY_CATEGORIES = EnumSet.of(
			TagCategory.STYLE, TagCategory.SUBJECT, TagCategory.MOOD);
	private static final Set<String> REQUIRED_AXES = Set.of("style", "subject", "mood");
	private static final Set<String> REQUIRED_DECISIONS = Set.of("allow", "review", "block");
	private static final Set<String> REQUIRED_MODERATION_CATEGORIES = Set.of("sexual", "violence");
	private static final int MAX_RECEIVED_SORT_ORDER = 999_999;
	private static final int TEMPORARY_SORT_ORDER_BASE = 1_000_000;

	private final AiAnalysisClient client;
	private final TagRepository tagRepository;
	private final TransactionTemplate transactionTemplate;

	public AiVocabularySyncService(
			AiAnalysisClient client,
			TagRepository tagRepository,
			TransactionTemplate transactionTemplate
	) {
		this.client = client;
		this.tagRepository = tagRepository;
		this.transactionTemplate = transactionTemplate;
	}

	public AiVocabularySyncResult synchronize() {
		AiVocabularyResponse vocabulary = client.vocabulary();
		List<TaxonomyTagDefinition> definitions = validateAndFlatten(vocabulary);
		return transactionTemplate.execute(status -> apply(vocabulary, definitions));
	}

	private AiVocabularySyncResult apply(
			AiVocabularyResponse vocabulary,
			List<TaxonomyTagDefinition> definitions
	) {
		List<Tag> existingTags = tagRepository.findAllTaxonomyTagsForUpdate(TAXONOMY_CATEGORIES);
		validateExistingMeaning(existingTags, definitions);
		for (int index = 0; index < existingTags.size(); index++) {
			existingTags.get(index).prepareTaxonomySortOrder(TEMPORARY_SORT_ORDER_BASE + index);
		}
		tagRepository.flush();

		Map<TagKey, Tag> existingByKey = existingTags.stream()
				.collect(Collectors.toMap(tag -> new TagKey(tag.getCategory(), tag.getCode()), Function.identity()));
		Map<TagKey, Tag> synchronizedTags = new HashMap<>();
		Set<TagKey> receivedKeys = definitions.stream()
				.map(definition -> new TagKey(definition.category(), definition.code()))
				.collect(Collectors.toSet());

		int createdCount = 0;
		int updatedCount = 0;

		for (TaxonomyTagDefinition definition : definitions) {
			if (definition.parentCode() != null) {
				continue;
			}
			TagKey key = new TagKey(definition.category(), definition.code());
			Tag tag = existingByKey.get(key);
			if (tag == null) {
				tag = Tag.createTaxonomy(
						definition.category(), definition.code(), definition.displayName(), definition.sortOrder(),
						null, vocabulary.version());
				tagRepository.save(tag);
				createdCount++;
			} else {
				tag.synchronizeTaxonomy(
						definition.displayName(), definition.sortOrder(), null, vocabulary.version());
				updatedCount++;
			}
			synchronizedTags.put(key, tag);
		}
		tagRepository.flush();

		for (TaxonomyTagDefinition definition : definitions) {
			if (definition.parentCode() == null) {
				continue;
			}
			TagKey key = new TagKey(definition.category(), definition.code());
			TagKey parentKey = new TagKey(definition.category(), definition.parentCode());
			Tag parent = synchronizedTags.get(parentKey);
			if (parent == null || parent.getId() == null) {
				throw new AiVocabularySyncException("parent tag was not persisted: " + definition.parentCode());
			}

			Tag tag = existingByKey.get(key);
			if (tag == null) {
				tag = Tag.createTaxonomy(
						definition.category(), definition.code(), definition.displayName(), definition.sortOrder(),
						parent.getId(), vocabulary.version());
				tagRepository.save(tag);
				createdCount++;
			} else {
				tag.synchronizeTaxonomy(
						definition.displayName(), definition.sortOrder(), parent.getId(), vocabulary.version());
				updatedCount++;
			}
			synchronizedTags.put(key, tag);
		}

		int deactivatedCount = 0;
		for (Tag existingTag : existingTags) {
			TagKey key = new TagKey(existingTag.getCategory(), existingTag.getCode());
			if (!receivedKeys.contains(key) && existingTag.isActive()) {
				existingTag.deactivateTaxonomy();
				deactivatedCount++;
			}
		}

		return new AiVocabularySyncResult(
				vocabulary.version(), createdCount, updatedCount, deactivatedCount, definitions.size());
	}

	private static void validateExistingMeaning(List<Tag> existingTags, List<TaxonomyTagDefinition> definitions) {
		Map<String, Tag> byCode = new HashMap<>();
		Map<Long, Tag> byId = new HashMap<>();
		for (Tag tag : existingTags) {
			Tag previous = byCode.putIfAbsent(tag.getCode(), tag);
			if (previous != null && previous.getCategory() != tag.getCategory()) {
				throw invalid("historical tag code is used by multiple axes: " + tag.getCode());
			}
			byId.put(tag.getId(), tag);
		}
		for (TaxonomyTagDefinition definition : definitions) {
			Tag existing = byCode.get(definition.code());
			if (existing == null) continue;
			Tag parent = existing.getParentId() == null ? null : byId.get(existing.getParentId());
			if (existing.getParentId() != null
					&& (parent == null || parent.getCategory() != existing.getCategory())) {
				throw invalid("historical tag has an unknown parent: " + definition.code());
			}
			String existingParentCode = parent == null ? null : parent.getCode();
			if (existing.getCategory() != definition.category()
					|| !existing.getDisplayName().equals(definition.displayName())
					|| !Objects.equals(existingParentCode, definition.parentCode())) {
				throw invalid("historical tag code changed meaning: " + definition.code());
			}
		}
	}

	private static List<TaxonomyTagDefinition> validateAndFlatten(AiVocabularyResponse vocabulary) {
		requireText(vocabulary.version(), "version");
		if (vocabulary.axes() == null || vocabulary.axes().size() != REQUIRED_AXES.size()) {
			throw invalid("axes must contain style, subject, and mood exactly once");
		}
		if (vocabulary.maxSubTags() == null || vocabulary.maxSubTags() < 0
				|| vocabulary.maxFreeTags() == null || vocabulary.maxFreeTags() < 0) {
			throw invalid("tag limits must not be negative");
		}

		Map<String, AiVocabularyResponse.Axis> axes = new LinkedHashMap<>();
		for (AiVocabularyResponse.Axis axis : vocabulary.axes()) {
			if (axis == null) {
				throw invalid("axis must not be null");
			}
			String name = requireText(axis.name(), "axis.name").toLowerCase(Locale.ROOT);
			if (!REQUIRED_AXES.contains(name) || axes.putIfAbsent(name, axis) != null) {
				throw invalid("unknown or duplicate axis: " + name);
			}
			validateAxis(axis, name);
		}
		if (!axes.keySet().equals(REQUIRED_AXES)) {
			throw invalid("axes must contain style, subject, and mood");
		}
		validateModeration(vocabulary.moderation());

		List<TaxonomyTagDefinition> definitions = new ArrayList<>();
		Set<String> allCodes = new HashSet<>();
		for (Map.Entry<String, AiVocabularyResponse.Axis> axisEntry : axes.entrySet()) {
			TagCategory category = TagCategory.valueOf(axisEntry.getKey().toUpperCase(Locale.ROOT));
			Set<Integer> parentOrders = new HashSet<>();
			for (AiVocabularyResponse.Entry entry : axisEntry.getValue().entries()) {
				validateEntry(entry, axisEntry.getKey(), null, allCodes, parentOrders);
				definitions.add(new TaxonomyTagDefinition(
						category, entry.code(), entry.ko(), entry.order(), null));
				Set<Integer> childOrders = new HashSet<>();
				for (AiVocabularyResponse.Entry child : entry.sub()) {
					validateEntry(child, axisEntry.getKey(), entry.code(), allCodes, childOrders);
					definitions.add(new TaxonomyTagDefinition(
							category, child.code(), child.ko(), child.order(), entry.code()));
				}
			}
		}
		return definitions;
	}

	private static void validateAxis(AiVocabularyResponse.Axis axis, String name) {
		requireText(axis.ko(), name + ".ko");
		requireText(axis.purpose(), name + ".purpose");
		if (axis.editable() == null || axis.maxTags() == null || axis.minTags() == null
				|| axis.minConfidence() == null || axis.entries() == null
				|| axis.minTags() < 0 || axis.maxTags() < axis.minTags()
				|| outsideUnitInterval(axis.minConfidence())) {
			throw invalid("invalid axis policy: " + name);
		}
		if ("style".equals(name)
				&& (!"matching".equals(axis.purpose()) || axis.editable()
				|| axis.minTags() != 1 || axis.maxTags() != 1 || axis.entries().isEmpty())) {
			throw invalid("style axis must be non-editable matching taxonomy with exactly one result");
		}
	}

	private static void validateEntry(
			AiVocabularyResponse.Entry entry,
			String axis,
			String parentCode,
			Set<String> allCodes,
			Set<Integer> siblingOrders
	) {
		if (entry == null) {
			throw invalid("vocabulary entry must not be null");
		}
		String code = requireText(entry.code(), "entry.code");
		if (!code.equals(code.toLowerCase(Locale.ROOT)) || code.matches(".*[\\s#,.].*")) {
			throw invalid("invalid tag code: " + code);
		}
		requireText(entry.ko(), code + ".ko");
		if (entry.order() == null || entry.order() < 0 || entry.order() > MAX_RECEIVED_SORT_ORDER
				|| !siblingOrders.add(entry.order())) {
			throw invalid("invalid or duplicate sibling order: " + code);
		}
		if (!allCodes.add(code)) {
			throw invalid("duplicate tag code: " + code);
		}
		if (entry.sub() == null) {
			throw invalid("sub list must be present: " + code);
		}
		if (parentCode != null && !entry.sub().isEmpty()) {
			throw invalid("nested sub tags are not supported: " + code);
		}
		if (parentCode != null && !code.startsWith(parentCode + "-")) {
			throw invalid("sub tag code must start with its parent code: " + code);
		}
		if (!"subject".equals(axis) && !entry.sub().isEmpty()) {
			throw invalid("only subject tags can have sub tags: " + code);
		}
	}

	private static void validateModeration(AiVocabularyResponse.Moderation moderation) {
		if (moderation == null || moderation.decisions() == null
				|| moderation.decisions().size() != REQUIRED_DECISIONS.size()
				|| !new HashSet<>(moderation.decisions()).equals(REQUIRED_DECISIONS)
				|| moderation.reviewThreshold() == null || moderation.blockThreshold() == null
				|| outsideUnitInterval(moderation.reviewThreshold())
				|| outsideUnitInterval(moderation.blockThreshold())
				|| moderation.reviewThreshold().compareTo(moderation.blockThreshold()) >= 0
				|| moderation.editable() == null || moderation.editable()
				|| moderation.publicValue() == null || moderation.publicValue()) {
			throw invalid("invalid moderation policy");
		}
		if (moderation.categories() == null
				|| moderation.categories().size() != REQUIRED_MODERATION_CATEGORIES.size()) {
			throw invalid("invalid moderation categories");
		}
		Set<String> categoryCodes = new HashSet<>();
		for (AiVocabularyResponse.ModerationCategory category : moderation.categories()) {
			if (category == null) {
				throw invalid("moderation category must not be null");
			}
			categoryCodes.add(requireText(category.code(), "moderation.category.code"));
			requireText(category.ko(), "moderation.category.ko");
		}
		if (!categoryCodes.equals(REQUIRED_MODERATION_CATEGORIES)) {
			throw invalid("unknown or duplicate moderation category");
		}
	}

	private static boolean outsideUnitInterval(BigDecimal value) {
		return value.signum() < 0 || value.compareTo(BigDecimal.ONE) > 0;
	}

	private static String requireText(String value, String field) {
		if (value == null || value.isBlank()) {
			throw invalid(field + " must not be blank");
		}
		return value;
	}

	private static AiVocabularySyncException invalid(String message) {
		return new AiVocabularySyncException("Invalid AI vocabulary: " + message);
	}

	private record TagKey(TagCategory category, String code) {
	}

	private record TaxonomyTagDefinition(
			TagCategory category,
			String code,
			String displayName,
			int sortOrder,
			String parentCode
	) {
	}
}
