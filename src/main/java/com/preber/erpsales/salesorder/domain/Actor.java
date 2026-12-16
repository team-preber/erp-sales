package com.preber.erpsales.salesorder.domain;

/**
 * 발주 요청, 승인, 반려, 취소, 도착 확인을 실행한 사원
 * JWT의 sub, name, role 클레임에서 만들며 엔티티 헤더와 이력에 스냅샷으로 남긴다.
 */
public record Actor(Long userId, String name, String role) {
}
