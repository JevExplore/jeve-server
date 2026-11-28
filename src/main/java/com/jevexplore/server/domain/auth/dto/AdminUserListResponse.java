package com.jevexplore.server.domain.auth.dto;

import java.util.List;

/** 만든 순서대로 */
public record AdminUserListResponse(List<AdminUserResponse> users) {
}
