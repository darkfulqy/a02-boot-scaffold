# Redis 集合计数复现实验

对应 [优化提案 #256](https://github.com/xw19980224/a02-boot-scaffold/issues/256) 和 [PR #257](https://github.com/xw19980224/a02-boot-scaffold/pull/257)。此目录只在独立复现分支中，主 PR 保持两个文件。基于 PR 提交 `da4e695a`，实验由 OpenAI Codex 辅助编写并在本机执行。

## 运行

需要 JDK 17、Maven 3.9、Python 3.10+ 和可在命令行使用的 Redis 7。以下命令从本分支的仓库根目录执行。两段脚本都在 127.0.0.1 的随机端口使用临时 Redis，不连接业务实例，退出时回收进程与数据。

```sh
python3 benchmarks/redis-count/run_it.py
python3 benchmarks/redis-count/measure.py
```

第一个脚本在独立 JVM 中运行 4 个集成测试。第二个脚本使用第一步生成的 Surefire 报告提取类路径，编译并执行 SizeProbe.java。两步均使用本仓库的 RedisUtils 实现。

## 如何看结果

每个值为 64 字节，列表和集合使用相同的一组互异值。哈希的字段名为 9 字节。Redisson 使用 StringCodec，连接池大小限制为 1。回环代理记录发送的 Redis 命令及往返字节数，不在该连接上插入额外的统计命令。每种操作执行 5 次，检查元素数量正确、每次只有一条命令，且每次测量的字节数一致。样本和总数分别为 100 和 10,000。

| 10,000 项 | 取回全部内容后计数 | 直接计数 | 单次回复字节对照 |
|---|---|---|---|
| 列表 | LRANGE | LLEN | 710,008 → 8 |
| 集合 | SMEMBERS | SCARD | 710,008 → 8 |
| 哈希 | HGETALL | HLEN | 860,008 → 8 |

完整输出见 [results.tsv](results.tsv)。测量对象为单机 Redis 的协议回复体积，不含 TCP 等开销。没有测量线上响应时间或推算吞吐量。Redis 版本、编解码器或字段长度变化会影响结果。
