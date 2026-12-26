# Ví dụ: dùng pack làm cho MythicArmors với CatArmor

Ví dụ này dùng pack `fantasy_armors_vol_8` (Nazgul's Forge). Pack khác làm cho MythicArmors cũng làm tương tự, miễn là có file `.bbmodel` gốc và các nhóm trong model đúng tên ở mục [Model rules](../README.md#model-rules).

Ba model `druidic_armor`, `lich_guard_armor` và `omen_of_eclipse_armor` của pack chạy được mà không cần sửa: đủ chestplate, leggings và boots, có cả texture động và phần phát sáng.

## CatArmor hoạt động thế nào

1. Bỏ `.bbmodel` vào `plugins/CatArmor/models`. **Tên file là tên bộ giáp.**
2. CatArmor tạo pack và tự đưa vào ItemsAdder, Nexo hoặc CraftEngine.
3. Item nào có `asset_id: catarmor:<tên bộ>_<chestplate|leggings|boots>` thì hiện giáp 3D.

## Các bước

### 1. Gỡ MythicArmors

Shader của MythicArmors thay cùng file `entity` với CatArmor, nên hai bên không chạy chung được. Sao lưu trước, rồi:

- Gỡ plugin MythicArmors và pack do nó tạo ra.
- Nếu các file đó đã được chép vào ItemsAdder, xóa chúng trong `plugins/ItemsAdder/contents/nazguls_forge/resourcepack`: `mythicarmors_*`, `assets/mythicarmor`, `assets/minecraft/emf` và `pack.mcmeta`.

### 2. Chép model

Chép 3 file `.bbmodel` trong thư mục `MythicArmors/.../models` của pack vào `plugins/CatArmor/models`, giữ nguyên tên.

### 3. Sửa config item

Mở `fantasy_armors_vol_8.yml` và dùng Find & Replace. Cách này đúng cho cả bản ItemsAdder và bản Nexo:

| Tìm | Thay bằng |
|---|---|
| `mythicarmor:` | `catarmor:` |
| `_chest_piece` | `_chestplate` |
| `_legs_piece` | `_leggings` |
| `_feet_piece` | `_boots` |

Kết quả với ItemsAdder:

```yaml
nbt: '{components:{"minecraft:equippable":{"slot":"chest","asset_id":"catarmor:druidic_armor_chestplate"}}}'
```

Kết quả với Nexo:

```yaml
Components:
  equippable:
    slot: CHEST
    asset_id: catarmor:druidic_armor_chestplate
```

### 4. Chỉ với ItemsAdder: tắt shader giáp của nó

Trong `plugins/ItemsAdder/config.yml`:

```yaml
resource-pack:
  zip:
    custom_armors_shaders_legacy:
      vanilla:
        generate_shader:
          1_21_5_plus: false
```

### 5. Khởi động lại và thử

Khởi động lại server, chạy `/catarmor reload`, rồi vào lại game:

```
/catarmor give <tên bạn> druidic_armor
/catarmor check <tên bạn>
```

Nếu giáp này hiện 3D, lấy item `druidic_chestplate_3d` mới từ ItemsAdder hoặc Nexo để thử config. Nếu không, `/catarmor check` sẽ báo lý do.

## Lưu ý

- **Mũ:** 3 model này không có nhóm `head`, nên CatArmor không tạo mũ. Dùng tiếp `druidic_helmet`, `lich_guard_helmet` và `omen_of_eclipse_helmet` có sẵn trong pack.
- **Lỗi có sẵn trong config Nexo của pack:** sửa `NETERHITE_SWORD` thành `NETHERITE_SWORD`, và thêm `material: PAPER` cho `lich_guard_helmet` giống hai mũ kia.
- **Chỉ để một plugin gửi pack:** xem [One pack plugin per server](../README.md#one-pack-plugin-per-server).
- **Phiên bản client thấy 3D:** xem [Who sees what](../README.md#who-sees-what).
