package com.minibank.common.health;

/**
 * /health 응답 본문. JSON으로 {"status": "UP", "db": "UP"} 형태가 된다.
 * 접속 정보(주소·계정·비밀번호)는 담지 않는다.
 *
 * @param status 앱 전체 상태. 필요한 구성 요소가 모두 UP이어야 UP
 * @param db     DB 연결 상태
 */
public record HealthResponse(HealthStatus status, HealthStatus db) {
}
