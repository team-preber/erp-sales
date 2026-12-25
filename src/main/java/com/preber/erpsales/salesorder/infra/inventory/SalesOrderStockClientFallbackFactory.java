package com.preber.erpsales.salesorder.infra.inventory;

import com.preber.erpsales.global.feign.RethrowingFallbackFactory;
import org.springframework.stereotype.Component;

@Component
public class SalesOrderStockClientFallbackFactory extends RethrowingFallbackFactory<SalesOrderStockClient> {

    public SalesOrderStockClientFallbackFactory() {
        super(SalesOrderStockClient.class);
    }
}
