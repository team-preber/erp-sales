package com.preber.erpsales;

import org.springframework.boot.SpringApplication;

public class TestErpSalesApplication {

    public static void main(String[] args) {
        SpringApplication.from(ErpSalesApplication::main).with(TestcontainersConfiguration.class).run(args);
    }

}
