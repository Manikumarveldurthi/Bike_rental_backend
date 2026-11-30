package com.business.bikerental.config;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Configuration;

/** Redis-backed Spring Cache. TTL is set in application.yml; per-cache TTLs arrive with the catalogue module. */
@Configuration
@EnableCaching
public class CacheConfig {}
