package com.preber.erpsales.salesorder.infra.inventory;

import com.preber.erpsales.global.feign.RethrowingFallbackFactory;
import org.springframework.stereotype.Component;

@Component
public class InventoryWarehouseClientFallbackFactory extends RethrowingFallbackFactory<InventoryWarehouseClient> {

    public InventoryWarehouseClientFallbackFactory() {
        super(InventoryWarehouseClient.class);
    }
}
