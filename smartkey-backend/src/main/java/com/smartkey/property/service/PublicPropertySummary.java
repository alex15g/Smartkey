package com.smartkey.property.service;

import java.time.Instant;

//only what a crawler needs to build the sitemap
public record PublicPropertySummary(String slug, Instant updatedAt) { }
