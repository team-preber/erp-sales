package com.preber.erpsales.salesorder.application;

import com.preber.erpsales.salesorder.domain.SalesOrderNumberSequence;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderNumberSequenceRepository;
import java.time.Instant;
import java.time.ZoneId;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * SO 번호 채번 (SO-{연도}-{4자리})
 * 주문 생성 서비스의 트랜잭션 안에서만 호출한다(MANDATORY).
 * 주문 저장이 롤백되면 순번 증가도 함께 롤백되어 번호가 비지 않는다.
 */
@Component
@RequiredArgsConstructor
public class SalesOrderNumberGenerator {

    // 업무 연도는 한국 시간 기준
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");
    private static final String NUMBER_FORMAT = "SO-%d-%04d";

    private final SalesOrderNumberSequenceRepository sequenceRepository;

    @Transactional(propagation = Propagation.MANDATORY)
    public String generate(Instant requestedAt) {
        int year = requestedAt.atZone(BUSINESS_ZONE).getYear();
        sequenceRepository.insertIfAbsent(year);
        SalesOrderNumberSequence sequence = sequenceRepository.findForUpdate(year)
                .orElseThrow(() -> new IllegalStateException("SO 번호 채번 행이 없습니다. year=" + year));
        int seq = sequence.next();
        // 9999 초과는 MVP에서 막지 않는다. 자리수만 늘어난다 (SO-2026-10000).
        return String.format(NUMBER_FORMAT, year, seq);
    }
}
