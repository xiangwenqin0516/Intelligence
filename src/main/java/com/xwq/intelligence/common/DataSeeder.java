package com.xwq.intelligence.common;

import com.xwq.intelligence.expense.ExpenseCategoryService;
import com.xwq.intelligence.ledger.LedgerSeederService;
import com.xwq.intelligence.user.User;
import com.xwq.intelligence.user.UserRepository;
import com.xwq.intelligence.user.group.UserGroup;
import com.xwq.intelligence.user.group.UserGroupRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 应用启动时预置基础数据。
 * <p>v1 中预置用户组 + 给所有用户预置 6 个费用类别。逻辑：仅当 DB 中没有数据时才执行，</p>
 * <p>不会覆盖你后续在 UI 上手动添加/修改的。</p>
 */
@Component
@Order(1)
public class DataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final UserGroupRepository groupRepository;
    private final UserRepository userRepository;
    private final ExpenseCategoryService expenseCategoryService;
    private final LedgerSeederService ledgerSeederService;

    public DataSeeder(UserGroupRepository groupRepository,
                      UserRepository userRepository,
                      ExpenseCategoryService expenseCategoryService,
                      LedgerSeederService ledgerSeederService) {
        this.groupRepository = groupRepository;
        this.userRepository = userRepository;
        this.expenseCategoryService = expenseCategoryService;
        this.ledgerSeederService = ledgerSeederService;
    }

    @Override
    @Transactional
    public void run(String... args) {
        seedDefaultGroups();
        seedExpenseCategories();
        seedLedgerPresets();
    }

    private void seedDefaultGroups() {
        long count = groupRepository.count();
        if (count > 0) {
            log.info("DataSeeder: 检测到 {} 个现有用户组，跳过预置", count);
            return;
        }
        List<UserGroup> defaults = List.of(
            UserGroup.builder()
                .name("家人")
                .description("家庭成员（如父母、配偶、子女）")
                .build(),
            UserGroup.builder()
                .name("朋友")
                .description("信任的朋友")
                .build(),
            UserGroup.builder()
                .name("同事")
                .description("工作相关的同事")
                .build(),
            UserGroup.builder()
                .name("其他")
                .description("其他类型用户")
                .build()
        );
        defaults.forEach(groupRepository::save);
        log.info("DataSeeder: 已预置 {} 个默认用户组 [{}]",
            defaults.size(),
            defaults.stream().map(UserGroup::getName).toList());
    }

    /**
     * 给每个用户预置 6 个系统费用类别。
     * 已有则跳过（幂等）。
     */
    private void seedExpenseCategories() {
        List<User> users = userRepository.findAll();
        for (User u : users) {
            expenseCategoryService.seedPresetsForUser(u.getId());
        }
    }

    /**
     * 给每个用户预置记账本的 4 个系统账户 + 20 个系统类别。
     * 已有则跳过（幂等）。这是 common 包对 ledger 包唯一的依赖点，方向为 common → ledger。
     */
    private void seedLedgerPresets() {
        List<User> users = userRepository.findAll();
        for (User u : users) {
            ledgerSeederService.seedPresetsForUser(u.getId());
        }
    }
}
