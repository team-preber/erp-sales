package com.preber.erpsales.salesorder.api.dto.request;

import com.preber.erpsales.salesorder.application.SalesOrderCreateContext;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderLineDraft;
import com.preber.erpsales.salesorder.domain.Urgency;
import com.preber.erpsales.salesorder.infra.item.ItemInfo;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 발주 요청 등록 (SO-04)
 * 형식 검증(필수, 길이, 최소값)은 bean validation으로 한다.
 * 도착 희망일 범위(INVALID_ARRIVAL_DATE), 50행 초과(TOO_MANY_LINES), 중복 부품(DUPLICATE_ITEM)은
 * 명세의 오류 코드로 응답해야 해서 SalesOrderCreateService가 검증한다.
 */
@Schema(description = "발주 요청 등록 요청")
public record CreateSalesOrderRequest(
        @Schema(description = "도착 희망일 (한국 날짜 기준 내일부터 60일 이내)", example = "2026-12-20")
        @NotNull(message = "도착 희망일을 입력해 주세요.")
        LocalDate desiredArrivalDate,

        @Schema(description = "요청 메모 (최대 500자)", example = "주말 전 도착 부탁드립니다", nullable = true)
        @Size(max = 500, message = "요청 메모는 500자 이하여야 합니다.")
        String requestMemo,

        @Schema(description = "요청 품목 (1~50행, 같은 부품 중복 불가)")
        @NotEmpty(message = "요청할 부품을 하나 이상 추가해 주세요.")
        List<@NotNull(message = "요청 품목을 입력해 주세요.") @Valid Line> lines
) {

    // 빈 메모는 null로 저장
    public CreateSalesOrderRequest {
        requestMemo = requestMemo == null || requestMemo.isBlank() ? null : requestMemo.strip();
    }

    @Schema(description = "요청 품목")
    public record Line(
            @Schema(description = "부품 ID", example = "214")
            @NotNull(message = "부품을 선택해 주세요.")
            @Positive(message = "부품 ID가 올바르지 않습니다.")
            Long itemId,

            @Schema(description = "수량 (1 이상)", example = "3")
            @NotNull(message = "수량을 입력해 주세요.")
            @Positive(message = "수량은 1 이상이어야 합니다.")
            Long quantity,

            @Schema(description = "긴급도 (기본 NORMAL)", example = "NORMAL", nullable = true)
            Urgency urgency
    ) {

        // 긴급도를 보내지 않으면 NORMAL
        public Line {
            urgency = urgency == null ? Urgency.NORMAL : urgency;
        }
    }

    public List<Long> itemIds() {
        return lines.stream().map(Line::itemId).toList();
    }

    // 채번 결과와 검증을 마친 창고, 부품 스냅샷, 요청자로 발주 엔티티를 만든다.
    public SalesOrder toEntity(String orderNumber, SalesOrderCreateContext context) {
        return SalesOrder.builder()
                .orderNumber(orderNumber)
                .branchWarehouseId(context.branchWarehouse().id())
                .branchWarehouseName(context.branchWarehouse().name())
                .shippingWarehouseId(context.shippingWarehouse().id())
                .shippingWarehouseName(context.shippingWarehouse().name())
                .desiredArrivalDate(desiredArrivalDate)
                .requestMemo(requestMemo)
                .requester(context.requester())
                .requestedAt(context.requestedAt())
                .lines(lines.stream().map(line -> toDraft(line, context.items().get(line.itemId()))).toList())
                .build();
    }

    private static SalesOrderLineDraft toDraft(Line line, ItemInfo item) {
        return new SalesOrderLineDraft(
                item.id(),
                item.sku(),
                item.name(),
                item.unit(),
                BigDecimal.valueOf(item.unitPrice()),
                line.urgency(),
                line.quantity());
    }
}
