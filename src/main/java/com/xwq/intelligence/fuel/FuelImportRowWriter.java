package com.xwq.intelligence.fuel;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 油耗批量导入的「逐行落库」单元（M1）。
 *
 * <h3>为什么每行一个独立事务</h3>
 * <p>导入的语义是「单行失败不影响其他行」，但 JPA 的 save 一旦抛异常（约束冲突、
 * 空值等），当前事务会被标记成 rollback-only，外层 {@code catch} 住继续跑，
 * 最终在提交时抛 {@code UnexpectedRollbackException}，整批回滚。</p>
 *
 * <p>{@code REQUIRES_NEW} 让每行独立提交/回滚；{@code saveAndFlush} 保证异常在
 * 这个方法里抛出（而不是拖到事务提交时），外层能准确拿到失败原因。</p>
 */
@Service
public class FuelImportRowWriter {

    private final FuelRecordRepository recordRepository;

    public FuelImportRowWriter(FuelRecordRepository recordRepository) {
        this.recordRepository = recordRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public FuelRecord save(FuelRecord record) {
        return recordRepository.saveAndFlush(record);
    }
}
