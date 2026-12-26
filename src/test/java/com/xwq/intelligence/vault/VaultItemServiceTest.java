package com.xwq.intelligence.vault;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.vault.dto.VaultItemDTO;
import com.xwq.intelligence.vault.dto.VaultItemRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

/**
 * {@link VaultItemService} 单元测试。
 *
 * <p>重点覆盖「用户自定义密钥 + 条目级用户名加密」引入后的新语义：</p>
 * <ul>
 *   <li>条目级「是否加密用户名」开关：加密时明文列留空、密文另存，关闭时还原成明文；</li>
 *   <li>未带密钥时，用户名解不出 → DTO 里 {@code username=null, locked=true}；</li>
 *   <li>关键词搜索改为内存匹配：能匹配到加密存储的用户名；</li>
 *   <li>写入时缺密钥 → 直接拒绝，而不是偷偷用主密钥加密。</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class VaultItemServiceTest {

    private static final Long USER_ID = 3L;
    private static final Long APP_ID = 1L;

    @Mock private VaultItemRepository itemRepository;
    @Mock private VaultAppRepository appRepository;

    private final List<VaultItem> items = new ArrayList<>();

    private CryptoService cryptoService;
    private VaultItemService service;
    private VaultKeyContext masterCtx;

    @BeforeEach
    void setUp() {
        cryptoService = new CryptoService(
            Base64.getEncoder().encodeToString(new byte[32]), new String[]{"prod"});
        cryptoService.register();
        service = new VaultItemService(itemRepository, appRepository, cryptoService);
        masterCtx = VaultKeyContext.masterMode();

        lenient().when(appRepository.findByIdAndUserId(APP_ID, USER_ID))
            .thenReturn(Optional.of(VaultApp.builder().id(APP_ID).userId(USER_ID).name("GitHub")
                .itemCount(0).build()));
        lenient().when(appRepository.findAllById(any())).thenReturn(List.of(
            VaultApp.builder().id(APP_ID).userId(USER_ID).name("GitHub").itemCount(0).build()));
        lenient().when(appRepository.findById(APP_ID)).thenReturn(Optional.of(
            VaultApp.builder().id(APP_ID).userId(USER_ID).name("GitHub").itemCount(0).build()));
        lenient().when(appRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(itemRepository.countByAppId(APP_ID)).thenReturn((long) items.size());
        lenient().when(itemRepository.findByUserIdOrderByCreatedAtDesc(USER_ID)).thenAnswer(inv -> items);
        lenient().when(itemRepository.findByUserIdAndAppIdOrderByCreatedAtDesc(USER_ID, APP_ID))
            .thenAnswer(inv -> items);
        lenient().when(itemRepository.findByIdAndUserId(any(), any())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            return items.stream().filter(i -> i.getId().equals(id)).findFirst();
        });
        lenient().when(itemRepository.save(any())).thenAnswer(inv -> {
            VaultItem item = inv.getArgument(0);
            if (item.getId() == null) item.setId((long) (items.size() + 1));
            items.removeIf(r -> r.getId().equals(item.getId()));
            items.add(item);
            return item;
        });
    }

    @Test
    void create_with_encrypt_username_stores_cipher_and_nulls_plain_column() {
        VaultItemDTO dto = service.create(USER_ID, request("alice", "p@ss", true), masterCtx);

        VaultItem saved = items.get(0);
        assertTrue(saved.getUsernameEncrypted());
        assertNull(saved.getUsername());
        assertNotNull(saved.getUsernameCipher());
        assertNotEquals("alice", saved.getUsernameCipher());
        // DTO 里仍回显明文用户名
        assertEquals("alice", dto.username());
        assertTrue(dto.usernameEncrypted());
    }

    @Test
    void create_without_encrypt_username_keeps_plain_column() {
        service.create(USER_ID, request("alice", "p@ss", false), masterCtx);

        VaultItem saved = items.get(0);
        assertFalse(saved.getUsernameEncrypted());
        assertEquals("alice", saved.getUsername());
        assertNull(saved.getUsernameCipher());
    }

    @Test
    void update_toggling_encrypt_username_off_restores_plain_column() {
        service.create(USER_ID, request("alice", "p@ss", true), masterCtx);

        // 不改用户名，只把开关关掉 → 明文应还原
        service.update(USER_ID, items.get(0).getId(),
            new VaultItemRequest(APP_ID, "alice", null, null, null, null, false), masterCtx);

        VaultItem saved = items.get(0);
        assertFalse(saved.getUsernameEncrypted());
        assertEquals("alice", saved.getUsername());
        assertNull(saved.getUsernameCipher());
    }

    @Test
    void update_toggling_encrypt_username_on_keeps_plain_column_null() {
        service.create(USER_ID, request("alice", "p@ss", false), masterCtx);

        service.update(USER_ID, items.get(0).getId(),
            new VaultItemRequest(APP_ID, "alice", null, null, null, null, true), masterCtx);

        VaultItem saved = items.get(0);
        assertTrue(saved.getUsernameEncrypted());
        assertNull(saved.getUsername());
        assertNotNull(saved.getUsernameCipher());
    }

    @Test
    void missing_key_yields_locked_entry_instead_of_error() {
        service.create(USER_ID, request("alice", "p@ss", true), masterCtx);
        // 模拟「用户启用了自定义密钥，条目已用用户密钥加密」
        items.get(0).setKeyType(VaultItem.KEY_TYPE_USER);

        // 模拟「本次请求没带密钥」
        VaultKeyContext locked = VaultKeyContext.customModeLocked();
        List<VaultItemDTO> list = service.list(USER_ID, null, null, false, locked);

        assertEquals(1, list.size());
        assertNull(list.get(0).username());
        assertTrue(list.get(0).locked());
        assertTrue(list.get(0).usernameEncrypted());
    }

    @Test
    void reveal_without_key_is_rejected() {
        service.create(USER_ID, request("alice", "p@ss", true), masterCtx);
        items.get(0).setKeyType(VaultItem.KEY_TYPE_USER);

        BusinessException ex = assertThrows(BusinessException.class,
            () -> service.revealPassword(USER_ID, items.get(0).getId(), VaultKeyContext.customModeLocked()));
        assertEquals(ErrorCode.VAULT_KEY_REQUIRED, ex.getCode());
    }

    @Test
    void search_matches_decrypted_username_in_memory() {
        service.create(USER_ID, request("alice", "p@ss", true), masterCtx);

        // 用户名是密文，但服务端仍能解出来做内存匹配
        List<VaultItemDTO> hits = service.list(USER_ID, null, "ali", false, masterCtx);
        assertEquals(1, hits.size());

        List<VaultItemDTO> miss = service.list(USER_ID, null, "zzz", false, masterCtx);
        assertEquals(0, miss.size());
    }

    @Test
    void search_also_matches_notes() {
        service.create(USER_ID, new VaultItemRequest(APP_ID, "alice", "p@ss", null, "备用邮箱 a@b.com", null, false),
            masterCtx);

        List<VaultItemDTO> hits = service.list(USER_ID, null, "备用", false, masterCtx);
        assertEquals(1, hits.size());
    }

    @Test
    void create_with_custom_key_encrypts_with_user_key_not_master_key() {
        SecretKey userKey = new SecretKeySpec(new byte[32], "AES");
        VaultKeyContext customCtx = VaultKeyContext.customMode(userKey);

        service.create(USER_ID, request("alice", "p@ss", true), customCtx);

        VaultItem saved = items.get(0);
        assertEquals(VaultItem.KEY_TYPE_USER, saved.getKeyType());
        // 密文用用户密钥加密：主密钥解不开，用户密钥能解开
        assertNotEquals(cryptoService.doEncrypt("p@ss"), saved.getPasswordCipher());
        assertEquals("p@ss", AesGcm.decrypt(userKey, saved.getPasswordCipher()));
        assertEquals("alice", AesGcm.decrypt(userKey, saved.getUsernameCipher()));
    }

    @Test
    void update_only_username_keeps_item_key_type_consistent() {
        SecretKey userKey = new SecretKeySpec(new byte[32], "AES");
        VaultKeyContext customCtx = VaultKeyContext.customMode(userKey);
        service.create(USER_ID, request("alice", "p@ss", true), customCtx);

        // 只改用户名，不改密码：密码密文与 key_type 都必须还是用户密钥
        service.update(USER_ID, items.get(0).getId(),
            new VaultItemRequest(APP_ID, "alice2", null, null, null, null, true), customCtx);

        VaultItem saved = items.get(0);
        assertEquals(VaultItem.KEY_TYPE_USER, saved.getKeyType());
        assertEquals("p@ss", AesGcm.decrypt(userKey, saved.getPasswordCipher()));
        assertEquals("alice2", AesGcm.decrypt(userKey, saved.getUsernameCipher()));
    }

    @Test
    void update_with_custom_key_requires_the_key() {
        SecretKey userKey = new SecretKeySpec(new byte[32], "AES");
        VaultKeyContext customCtx = VaultKeyContext.customMode(userKey);
        service.create(USER_ID, request("alice", "p@ss", true), customCtx);

        // 客户端没带密钥却想写 → 直接拒绝，不能写出解不开的密文
        BusinessException ex = assertThrows(BusinessException.class,
            () -> service.update(USER_ID, items.get(0).getId(),
                new VaultItemRequest(APP_ID, "alice2", null, null, null, null, true),
                VaultKeyContext.customModeLocked()));
        assertEquals(ErrorCode.VAULT_KEY_REQUIRED, ex.getCode());
    }

    @Test
    void create_defaults_to_encrypting_username_when_custom_key_enabled() {
        SecretKey userKey = new SecretKeySpec(new byte[32], "AES");
        VaultKeyContext customCtx = VaultKeyContext.customMode(userKey);

        // encryptUsername 传 null → 自定义密钥模式下默认加密用户名
        service.create(USER_ID, new VaultItemRequest(APP_ID, "alice", "p@ss", null, null, null, null), customCtx);

        VaultItem saved = items.get(0);
        assertTrue(saved.getUsernameEncrypted());
        assertNull(saved.getUsername());
        assertNotNull(saved.getUsernameCipher());
    }

    @Test
    void wrong_key_is_rejected_instead_of_silently_returning_locked_entries() {
        service.create(USER_ID, request("alice", "p@ss", true), masterCtx);
        items.get(0).setKeyType(VaultItem.KEY_TYPE_USER);

        // 带了密钥但打错了：必须明确报错，否则整份列表静默变成「全是 🔒」，
        // 用户看不出是自己密钥错了，只会以为数据丢了。
        BusinessException ex = assertThrows(BusinessException.class,
            () -> service.list(USER_ID, null, null, false, VaultKeyContext.customModeRejected()));
        assertEquals(ErrorCode.VAULT_KEY_INVALID, ex.getCode());
    }

    @Test
    void wrong_key_is_rejected_on_get_reveal_and_totp() {
        service.create(USER_ID, request("alice", "p@ss", true), masterCtx);
        items.get(0).setKeyType(VaultItem.KEY_TYPE_USER);
        Long id = items.get(0).getId();

        assertEquals(ErrorCode.VAULT_KEY_INVALID, assertThrows(BusinessException.class,
            () -> service.getById(USER_ID, id, false, VaultKeyContext.customModeRejected())).getCode());
        assertEquals(ErrorCode.VAULT_KEY_INVALID, assertThrows(BusinessException.class,
            () -> service.revealPassword(USER_ID, id, VaultKeyContext.customModeRejected())).getCode());
        assertEquals(ErrorCode.VAULT_KEY_INVALID, assertThrows(BusinessException.class,
            () -> service.totpCode(USER_ID, id, VaultKeyContext.customModeRejected())).getCode());
    }

    private VaultItemRequest request(String username, String password, Boolean encryptUsername) {
        return new VaultItemRequest(APP_ID, username, password, null, null, null, encryptUsername);
    }
}
