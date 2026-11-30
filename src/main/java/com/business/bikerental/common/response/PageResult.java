package com.business.bikerental.common.response;

import java.util.List;

public record PageResult<T>(List<T> items, long total, int page, int size) {
    public static int clampSize(int size) { return Math.max(1, Math.min(size, 100)); }
    /** Deep OFFSET paging gets slower the further you go; cap it and let the owner narrow with search/filters. */
    public static int clampPage(int page) { return Math.max(0, Math.min(page, 500)); }
}
