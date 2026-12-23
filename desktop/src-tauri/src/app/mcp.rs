//! An MCP server on stdin and stdout (`maillet mcp`), the same as in Tasqlet and free of either: the app
//! hands in its tools as data (name, description, JSON Schema) and one function that answers a call.
//! Kept this way so it can move into the kit's crate (kit K6, K7).
//!
//! A call that fails comes back as a tool error with its message, so the assistant reads it (for
//! example "the task is no longer in focus") instead of an opaque protocol error.

use std::sync::Arc;

use rmcp::model::{
    CallToolRequestParams, CallToolResponse, CallToolResult, ContentBlock, GetPromptRequestParams,
    GetPromptResponse, GetPromptResult, Implementation, ListPromptsResult, ListToolsResult,
    PaginatedRequestParams, ServerCapabilities, ServerConfig, Tool,
};
use rmcp::service::RequestContext;
use rmcp::{ErrorData, RoleServer, ServerHandler, ServiceExt};
use serde_json::{json, Value};

/// Answers a call of tool `name` with these arguments: the result for the assistant, or what went
/// wrong.
pub type Call = dyn Fn(&str, Option<Value>) -> Result<Value, String> + Send + Sync;

/// A prompt without arguments: name, description, the text it puts in the conversation.
pub struct Prompt {
    pub name: &'static str,
    pub description: &'static str,
    pub text: String,
}

/// What an app serves.
pub struct Server {
    pub name: &'static str,
    pub version: &'static str,
    /// Told to the assistant once, when it connects.
    pub instructions: String,
    /// `{name, description, inputSchema}` each.
    pub tools: Vec<Value>,
    pub prompts: Vec<Prompt>,
    pub call: Arc<Call>,
}

struct Handler {
    server: Server,
    tools: Vec<Tool>,
}

impl ServerHandler for Handler {
    fn get_info(&self) -> ServerConfig {
        ServerConfig::new(
            ServerCapabilities::builder()
                .enable_tools()
                .enable_prompts()
                .build(),
        )
        .with_server_info(Implementation::new(self.server.name, self.server.version))
        .with_instructions(self.server.instructions.clone())
    }

    async fn list_tools(
        &self,
        _request: Option<PaginatedRequestParams>,
        _context: RequestContext<RoleServer>,
    ) -> Result<ListToolsResult, ErrorData> {
        from_json(json!({ "tools": self.tools }))
    }

    async fn call_tool(
        &self,
        request: CallToolRequestParams,
        _context: RequestContext<RoleServer>,
    ) -> Result<CallToolResponse, ErrorData> {
        let call = self.server.call.clone();
        let name = request.name.to_string();
        let arguments = request.arguments.map(Value::Object);
        // The app answers over a socket or from its files: blocking, so off the async thread.
        let answer = tokio::task::spawn_blocking(move || call(&name, arguments))
            .await
            .map_err(|e| ErrorData::internal_error(e.to_string(), None))?;
        Ok(match answer {
            Ok(result) => {
                let text = serde_json::to_string_pretty(&result).unwrap_or_default();
                CallToolResult::success(vec![ContentBlock::text(text)])
            }
            Err(message) => CallToolResult::error(vec![ContentBlock::text(message)]),
        }
        .into())
    }

    async fn list_prompts(
        &self,
        _request: Option<PaginatedRequestParams>,
        _context: RequestContext<RoleServer>,
    ) -> Result<ListPromptsResult, ErrorData> {
        let prompts: Vec<Value> = self
            .server
            .prompts
            .iter()
            .map(|p| json!({ "name": p.name, "description": p.description }))
            .collect();
        from_json(json!({ "prompts": prompts }))
    }

    async fn get_prompt(
        &self,
        request: GetPromptRequestParams,
        _context: RequestContext<RoleServer>,
    ) -> Result<GetPromptResponse, ErrorData> {
        let prompt = self
            .server
            .prompts
            .iter()
            .find(|p| p.name == request.name)
            .ok_or_else(|| {
                ErrorData::invalid_params(format!("unknown prompt {}", request.name), None)
            })?;
        let result: GetPromptResult = from_json(json!({
            "description": prompt.description,
            "messages": [{ "role": "user", "content": { "type": "text", "text": prompt.text } }],
        }))?;
        Ok(result.into())
    }
}

/// The protocol's types are built from their JSON shape: stable across versions of `rmcp`.
fn from_json<T: serde::de::DeserializeOwned>(value: Value) -> Result<T, ErrorData> {
    serde_json::from_value(value).map_err(|e| ErrorData::internal_error(e.to_string(), None))
}

/// Serve until the assistant closes stdin.
pub fn serve(server: Server) -> Result<(), String> {
    let tools: Vec<Tool> = serde_json::from_value(Value::Array(server.tools.clone()))
        .map_err(|e| format!("a tool is not well-formed: {e}"))?;
    let handler = Handler { server, tools };
    let runtime = tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
        .map_err(|e| e.to_string())?;
    runtime.block_on(async move {
        let service = handler
            .serve(rmcp::transport::stdio())
            .await
            .map_err(|e| e.to_string())?;
        service.waiting().await.map_err(|e| e.to_string())?;
        Ok(())
    })
}
