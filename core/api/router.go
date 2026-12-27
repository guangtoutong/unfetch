package api

import (
	"crypto/subtle"
	"net/http"
	"strings"

	"github.com/go-chi/chi/v5"
	"github.com/go-chi/chi/v5/middleware"

	"unfetch/core/queue"
	"unfetch/core/types"
	"unfetch/core/web"
)

func corsMiddleware(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, POST, PATCH, DELETE, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type, Authorization")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusNoContent)
			return
		}
		next.ServeHTTP(w, r)
	})
}

// tokenAuth 如果配置了 RemoteToken，强制要求 Authorization: Bearer <token>
// /health 不做鉴权（健康检查）；同源访问通过 ?token= query 也可（兼容 SSE）
func tokenAuthMiddleware(cfg *types.Config) func(http.Handler) http.Handler {
	return func(next http.Handler) http.Handler {
		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			token := cfg.RemoteToken
			if token == "" {
				next.ServeHTTP(w, r)
				return
			}
			// 健康检查和 OPTIONS 不鉴权
			if r.URL.Path == "/health" || r.Method == http.MethodOptions {
				next.ServeHTTP(w, r)
				return
			}
			// 优先从 Authorization header 取
			provided := ""
			if auth := r.Header.Get("Authorization"); strings.HasPrefix(auth, "Bearer ") {
				provided = strings.TrimPrefix(auth, "Bearer ")
			} else if q := r.URL.Query().Get("token"); q != "" {
				provided = q
			}
			if subtle.ConstantTimeCompare([]byte(provided), []byte(token)) != 1 {
				w.WriteHeader(http.StatusUnauthorized)
				_, _ = w.Write([]byte(`{"error":"unauthorized"}`))
				return
			}
			next.ServeHTTP(w, r)
		})
	}
}

func NewRouter(mgr *queue.Manager, cfg *types.Config, saveCfg func(*types.Config) error) http.Handler {
	h := NewHandlers(mgr, cfg, saveCfg)

	r := chi.NewRouter()
	r.Use(corsMiddleware)
	r.Use(middleware.Recoverer)
	r.Use(middleware.RequestID)
	r.Use(tokenAuthMiddleware(cfg))

	r.Get("/health", h.Health)
	r.Post("/shutdown", h.Shutdown)

	// SSE 必须在 /tasks/{id} 之前注册，否则 {id} 会匹配 "events"
	r.Get("/tasks/events", h.TasksEvents)

	r.Post("/tasks", h.AddTask)
	r.Get("/tasks", h.ListTasks)

	// 批量接口必须在 /{id} 之前注册
	r.Delete("/tasks/trash", h.EmptyTrash)
	r.Patch("/tasks/trash/restore-all", h.RestoreAllTrashed)

	r.Get("/tasks/{id}", h.GetTask)
	r.Get("/tasks/{id}/stream", h.StreamTask)
	r.Head("/tasks/{id}/stream", h.StreamTask)
	r.Patch("/tasks/{id}/pause", h.PauseTask)
	r.Patch("/tasks/{id}/resume", h.ResumeTask)
	r.Patch("/tasks/{id}/priority", h.SetTaskPriority)
	r.Patch("/tasks/{id}/trash", h.TrashTask)
	r.Patch("/tasks/{id}/restore", h.RestoreTask)
	r.Delete("/tasks/{id}", h.DeleteTask)

	r.Get("/config", h.GetConfig)
	r.Patch("/config", h.UpdateConfig)

	r.Get("/system-proxy", h.GetSystemProxy)
	r.Get("/deps/status", h.GetDepsStatus)
	r.Post("/deps/install", h.InstallDep)
	r.Post("/torrent/preview", h.PreviewTorrent)

	// 内嵌的 Web UI，挂载到 / 之外的所有未匹配路径
	// 注意：当远程模式启用时，Web UI 需要在 URL 中带 token （?token=）或同源请求自动注入
	r.Handle("/ui", http.RedirectHandler("/ui/", http.StatusFound))
	r.Handle("/ui/*", http.StripPrefix("/ui", web.Handler()))

	return r
}
