package com.ssafy.aicc.artwork.repository;

public interface StyleCatalogProjection {

	Long getId();

	String getName();

	String getSlug();

	Integer getSortOrder();

	boolean isActive();

	long getWorkCount();
}
