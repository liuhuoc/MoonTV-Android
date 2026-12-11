//! 源注册表与健康度调度
//!
//! 源站质量参差不齐：有的返回慢、有的动不动挂。这里做两件事：
//! 1. 按健康分给源排序，健康的源优先
//! 2. 连续失败达到阈值的源自动熔断，冷却后恢复

use std::cmp::Ordering;
use std::collections::HashMap;
use std::sync::RwLock;
use std::time::{Duration, Instant};

use crate::model::{ApiSite, SourceHealthInfo};

/// 连续失败多少次触发熔断
const FAIL_THRESHOLD: u32 = 3;
/// 熔断持续时间
const CIRCUIT_DURATION: Duration = Duration::from_secs(300);
/// 每次成功/失败对健康分的调整幅度
const SUCCESS_BONUS: f64 = 6.0;
const FAIL_PENALTY: f64 = 25.0;

#[derive(Debug, Clone)]
struct Health {
    score: f64,
    success: u32,
    failures: u32,
    consecutive_failures: u32,
    circuit_open_until: Option<Instant>,
}

impl Default for Health {
    fn default() -> Self {
        Self {
            score: 70.0,
            success: 0,
            failures: 0,
            consecutive_failures: 0,
            circuit_open_until: None,
        }
    }
}

/// 线程安全的源注册表
pub struct SourceRegistry {
    sites: RwLock<Vec<ApiSite>>,
    health: RwLock<HashMap<String, Health>>,
}

impl SourceRegistry {
    pub fn new(sites: Vec<ApiSite>) -> Self {
        Self {
            sites: RwLock::new(sites),
            health: RwLock::new(HashMap::new()),
        }
    }

    /// 全部源的快照
    pub fn all_sites(&self) -> Vec<ApiSite> {
        self.sites.read().unwrap().clone()
    }

    /// 整体替换源列表（从配置加载时用）
    pub fn replace_all(&self, sites: Vec<ApiSite>) {
        *self.sites.write().unwrap() = sites;
        self.health.write().unwrap().clear();
    }

    /// 添加或更新一个源
    pub fn upsert_site(&self, site: ApiSite) {
        let mut sites = self.sites.write().unwrap();
        if let Some(existing) = sites.iter_mut().find(|s| s.key == site.key) {
            *existing = site;
        } else {
            sites.push(site);
        }
    }

    pub fn remove_site(&self, key: &str) {
        let mut sites = self.sites.write().unwrap();
        sites.retain(|s| s.key != key);
        self.health.write().unwrap().remove(key);
    }

    pub fn set_enabled(&self, key: &str, enabled: bool) {
        if let Some(site) = self.sites.write().unwrap().iter_mut().find(|s| s.key == key) {
            site.enabled = enabled;
        }
    }

    /// 返回本次搜索应该使用的源：已启用、未熔断，按健康分降序
    ///
    /// 如果所有源都在熔断中，则放开健康分最高的一个——宁可试一次也不能搜不出东西。
    pub fn ranked_sites(&self) -> Vec<ApiSite> {
        let sites = self.sites.read().unwrap();
        let health = self.health.read().unwrap();

        let enabled: Vec<ApiSite> = sites.iter().filter(|s| s.enabled).cloned().collect();
        if enabled.is_empty() {
            return Vec::new();
        }

        let is_open = |key: &str| -> bool {
            health
                .get(key)
                .and_then(|h| h.circuit_open_until)
                .map(|until| Instant::now() < until)
                .unwrap_or(false)
        };

        let mut pool: Vec<ApiSite> = enabled
            .iter()
            .filter(|s| !is_open(&s.key))
            .cloned()
            .collect();

        if pool.is_empty() {
            // 全熔断兜底：全部放开。
            // 之前只放开一个，结果那个源再超时一次就彻底搜不出东西——
            // 对聚合搜索来说「慢一点」远好于「什么都搜不到」。
            pool = enabled.clone();
        }

        pool.sort_by(|a, b| {
            score_of(&health, &b.key, b.priority)
                .partial_cmp(&score_of(&health, &a.key, a.priority))
                .unwrap_or(Ordering::Equal)
        });
        pool
    }

    pub fn record_success(&self, key: &str) {
        let mut health = self.health.write().unwrap();
        let h = health.entry(key.to_string()).or_default();
        h.success += 1;
        h.consecutive_failures = 0;
        h.circuit_open_until = None;
        h.score = (h.score + SUCCESS_BONUS).min(100.0);
    }

    /// 软失败：网络超时、连接被重置这类「源没坏、只是慢」的错误。
    /// 只扣健康分让它在排序里靠后，不计入熔断——否则一次弱网就能把所有源打死。
    pub fn record_soft_failure(&self, key: &str) {
        let mut health = self.health.write().unwrap();
        let h = health.entry(key.to_string()).or_default();
        h.failures += 1;
        h.score = (h.score - 5.0).max(0.0);
    }

    pub fn record_failure(&self, key: &str) {
        let mut health = self.health.write().unwrap();
        let h = health.entry(key.to_string()).or_default();
        h.failures += 1;
        h.consecutive_failures += 1;
        h.score = (h.score - FAIL_PENALTY).max(0.0);
        if h.consecutive_failures >= FAIL_THRESHOLD {
            h.circuit_open_until = Some(Instant::now() + CIRCUIT_DURATION);
            h.consecutive_failures = 0;
        }
    }

    pub fn health_snapshot(&self) -> Vec<SourceHealthInfo> {
        let sites = self.sites.read().unwrap();
        let health = self.health.read().unwrap();
        sites
            .iter()
            .map(|site| {
                let h = health.get(&site.key);
                let circuit_open = h
                    .and_then(|h| h.circuit_open_until)
                    .map(|until| Instant::now() < until)
                    .unwrap_or(false);
                SourceHealthInfo {
                    key: site.key.clone(),
                    name: site.name.clone(),
                    score: h.map(|h| h.score).unwrap_or(70.0),
                    success: h.map(|h| h.success).unwrap_or(0),
                    failures: h.map(|h| h.failures).unwrap_or(0),
                    circuit_open,
                }
            })
            .collect()
    }
}

fn score_of(health: &HashMap<String, Health>, key: &str, priority: i32) -> f64 {
    health.get(key).map(|h| h.score).unwrap_or(70.0) + priority as f64 * 0.5
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn 熔断后源被排除_全熔断时兜底全部放开() {
        let registry = SourceRegistry::new(vec![
            ApiSite::new("a", "A源", "http://a"),
            ApiSite::new("b", "B源", "http://b"),
        ]);
        // 把 a 源打到熔断
        for _ in 0..FAIL_THRESHOLD {
            registry.record_failure("a");
        }
        let snapshot = registry.health_snapshot();
        assert!(snapshot.iter().find(|s| s.key == "a").unwrap().circuit_open);

        let ranked = registry.ranked_sites();
        assert_eq!(ranked.len(), 1);
        assert_eq!(ranked[0].key, "b");

        // 把 b 也打到熔断 → 全熔断兜底：全部放开（慢一点好过搜不到）
        for _ in 0..FAIL_THRESHOLD {
            registry.record_failure("b");
        }
        assert_eq!(registry.ranked_sites().len(), 2);
    }

    #[test]
    fn 成功后恢复健康分并清除熔断() {
        let registry = SourceRegistry::new(vec![ApiSite::new("a", "A", "http://a")]);
        for _ in 0..FAIL_THRESHOLD {
            registry.record_failure("a");
        }
        assert!(registry.health_snapshot()[0].circuit_open);
        registry.record_success("a");
        let h = &registry.health_snapshot()[0];
        assert!(!h.circuit_open);
        assert_eq!(h.success, 1);
    }

    #[test]
    fn 禁用的源不参与排序() {
        let registry = SourceRegistry::new(vec![
            ApiSite::new("a", "A", "http://a"),
            ApiSite::new("b", "B", "http://b"),
        ]);
        registry.set_enabled("a", false);
        let ranked = registry.ranked_sites();
        assert_eq!(ranked.len(), 1);
        assert_eq!(ranked[0].key, "b");
    }

    /// 软失败（超时/网络抖动）只降分，绝不熔断。
    /// 这是「慢源降权」能生效的前提：降权让它排到后面，但不会被彻底踢出。
    #[test]
    fn 软失败只降分不熔断且源仍在池中() {
        let registry = SourceRegistry::new(vec![ApiSite::new("slow", "慢源", "http://slow")]);
        let before = registry.health_snapshot()[0].score;
        for _ in 0..10 {
            registry.record_soft_failure("slow");
        }
        let after = registry.health_snapshot().remove(0);
        assert!(after.score < before, "软失败应降低健康分");
        assert!(!after.circuit_open, "软失败不应触发熔断");
        assert_eq!(after.failures, 10);
        // 分数再低也仍留在候选池里，只是排序靠后
        assert_eq!(registry.ranked_sites().len(), 1);
    }

    #[test]
    fn 降权源排在健康源之后() {
        let registry = SourceRegistry::new(vec![
            ApiSite::new("slow", "慢源", "http://slow"),
            ApiSite::new("good", "好源", "http://good"),
        ]);
        for _ in 0..6 {
            registry.record_soft_failure("slow");
        }
        let ranked = registry.ranked_sites();
        assert_eq!(ranked[0].key, "good", "被降权的慢源应排在健康的源之后");
    }
}
