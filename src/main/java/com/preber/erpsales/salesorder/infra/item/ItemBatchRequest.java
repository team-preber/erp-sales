package com.preber.erpsales.salesorder.infra.item;

import java.util.List;

/**
 * Item INT-01 요청 본문
 */
public record ItemBatchRequest(List<Long> itemIds) {
}
