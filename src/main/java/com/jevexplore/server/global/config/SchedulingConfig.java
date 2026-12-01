package com.jevexplore.server.global.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** @Scheduled 작업 켜기. 지금은 참여 중 개월 수 다시 세기(#114)뿐 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
