use everything_domain::{ExternalTaskUpsert, TaskStatus};
use serde::{Deserialize, Deserializer};

fn double_option<'de, T, D>(deserializer: D) -> Result<Option<Option<T>>, D::Error>
where
    T: Deserialize<'de>,
    D: Deserializer<'de>,
{
    Option::<T>::deserialize(deserializer).map(Some)
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct ListQuery {
    pub status: Option<String>,
    pub para_item_id: Option<String>,
    pub limit: Option<i64>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct CreateBody {
    pub id: Option<String>,
    pub title: String,
    pub notes: Option<String>,
    pub status: Option<TaskStatus>,
    pub priority: Option<i64>,
    pub estimate_minutes: Option<i64>,
    pub para_item_id: Option<String>,
    pub due_date: Option<String>,
    pub external_source: Option<String>,
    pub external_id: Option<String>,
    pub external_url: Option<String>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct PatchBody {
    pub expected_rev: i64,
    pub title: Option<String>,
    #[serde(default, deserialize_with = "double_option")]
    pub notes: Option<Option<String>>,
    pub status: Option<TaskStatus>,
    pub priority: Option<i64>,
    #[serde(default, deserialize_with = "double_option")]
    pub estimate_minutes: Option<Option<i64>>,
    #[serde(default, deserialize_with = "double_option")]
    pub para_item_id: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    pub due_date: Option<Option<String>>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct RevBody {
    pub expected_rev: i64,
}

#[derive(Debug, Default, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct CompleteBody {
    #[expect(dead_code)]
    pub expected_rev: Option<i64>,
    #[expect(dead_code)]
    pub rev: Option<i64>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct SyncExternalBody {
    pub tasks: Vec<ExternalTaskUpsert>,
}
