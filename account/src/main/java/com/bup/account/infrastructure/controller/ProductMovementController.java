package com.bup.account.infrastructure.controller;

import com.bup.account.application.service.ProductMovementService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/product-movements")
@RequiredArgsConstructor
public class ProductMovementController {

    private final ProductMovementService productMovementService;
}
