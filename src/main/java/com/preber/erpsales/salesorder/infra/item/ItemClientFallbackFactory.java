package com.preber.erpsales.salesorder.infra.item;

import com.preber.erpsales.global.feign.RethrowingFallbackFactory;
import org.springframework.stereotype.Component;

@Component
public class ItemClientFallbackFactory extends RethrowingFallbackFactory<ItemClient> {

    public ItemClientFallbackFactory() {
        super(ItemClient.class);
    }
}
