package com.preber.erpsales.salesorder.api.dto.request;

import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;

@Schema(description = "발주 목록 검색 조건 (SO-01)")
public record SalesOrderSearchRequest(
        @Schema(description = "검색어 (발주 번호 또는 요청자 이름 부분 일치, 대소문자 무시)", example = "SO-2026")
        @Size(max = 50, message = "검색어는 50자 이하여야 합니다.")
        String keyword,

        @Schema(description = "요청 지점 창고 ID (본사 역할만 적용, 지점 역할은 무시하고 본인 지점으로 고정)", example = "102")
        @Positive(message = "창고 ID는 양수여야 합니다.")
        Long branchWarehouseId,

        @Schema(description = "상태 (쉼표 구분, 생략 시 REQUESTED,APPROVED,RECEIVED)", example = "REQUESTED,APPROVED")
        List<SalesOrderStatus> statuses,

        @Schema(description = "요청일 시작 (서울 날짜, 생략 시 종료일 포함 최근 90일)", example = "2026-09-18")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        LocalDate from,

        @Schema(description = "요청일 종료 (서울 날짜, 포함, 생략 시 오늘)", example = "2026-12-16")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        LocalDate to,

        @Schema(description = "true면 지연 발주만 (요청 또는 승인 상태이고 도착 희망일이 오늘보다 이전)", example = "false")
        Boolean overdue,

        @Schema(description = "페이지 번호 (0부터 시작, 생략 시 0)", example = "0")
        @PositiveOrZero(message = "페이지 번호는 0 이상이어야 합니다.")
        Integer page,

        @Schema(description = "페이지 크기 (1~50, 생략 시 10)", example = "10")
        @Positive(message = "페이지 크기는 1 이상이어야 합니다.")
        @Max(value = 50, message = "페이지 크기는 50 이하여야 합니다.")
        Integer size,

        @Schema(description = """
                정렬 조건 (`필드,방향`, 생략 시 `requestedAt,desc`, 정렬 조건은 하나만 지정)
                - 허용: requestedAt,desc, desiredArrivalDate,asc, urgency,desc (방향을 생략하면 허용 방향)
                """, example = "requestedAt,desc")
        @Size(max = 50, message = "정렬 조건은 50자 이하여야 합니다.")
        String sort
) {
}
