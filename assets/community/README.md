# 吐司社区投稿说明（已迁移独立仓库）

社区投稿数据（台账、索引、创作者头像与图标 WebP）已从 `Brhiza/tusi-icons` 主库与各 `pack/*` 分支剥离，统一迁移至独立开源数据仓库：

- **数据仓库**：`Brhiza/tusi-community`（本地默认位于同级目录 `../tusi-community`）
- **在线索引**：`https://tusi.cc/community/index.json`（由官网 `tusi-site` 边缘函数代理并动态注入统一的 `mirrors.json`）
- **APK 体积**：主包不再内置任何社区图片、头像或索引；客户端首次主动联网同步后，复用统一镜像源加速并按 SHA-256 校验落盘缓存，回退 `https://tusi.cc/community/`。

## 常用维护命令

```sh
./tusi community review <收件箱目录> [--out 预览图.png]
./tusi community inspect <投稿.zip>
./tusi community approve <投稿.zip> [--only 1,3] [--style glass] [--featured] [--popularity 1]
./tusi community edit-author <作者ID> [--name 昵称] [--bio 简介] [--bonus 5] [--clear-avatar]
./tusi community set-icon <条目ID> [--featured|--unfeatured] [--popularity 3]
./tusi community revoke [--entry <条目ID> | --author <作者ID>] [--remove-avatar]
./tusi community rebuild
./tusi community publish [-m "提交说明"] [--push]
./tusi community export-site ../tusi-site
```

完整开源授权边界（`TOAST-COMMUNITY-ATTRIBUTION-v1`）与撤稿说明见 `../tusi-community/README.md`。
