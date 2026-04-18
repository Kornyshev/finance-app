rootProject.name = "finance-app"

// Микросервисы
include(
    "services:api-gateway",
    "services:auth-service",
    "services:portfolio-service",
    "services:planner-service",
    "services:networth-service",
    "services:market-data-service"
)
