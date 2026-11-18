package com.smartkey.cabin.service;

import java.util.UUID;

public record CabinPhotoView(UUID id, String url, String contentType, long size, int order) { }
