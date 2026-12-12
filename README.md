# La Charreada Webapp — Java 21, Maven, Jenkins CI/CD & Agentic AI GitHub Actions

An interactive Mexican fast-food web app, **La Charreada**, built with **Java 21**, **Spring Boot 3.3.5** and **Maven**. It ships through two CI/CD pipelines:

- **Jenkins:** a multi-stage pipeline that tests, packages and uploads versioned artifacts to **AWS S3**.
- **GitHub Actions:** an **Agentic AI code review gate** that must approve a change before it deploys to **AWS S3** and **Amazon ECR**.

> The full illustrated guide is in [`La_Charreada_DevOps_Pipeline_Guide.pdf`](La_Charreada_DevOps_Pipeline_Guide.pdf).

---

## Contents

1. [Architecture & project structure](#1-architecture--project-structure)
2. [Local build & verification](#2-local-build--verification-java-21--maven)
3. [AWS S3, Amazon ECR & IAM setup](#3-aws-s3-amazon-ecr--iam-setup)
4. [Jenkins multi-stage pipeline](#4-jenkins-multi-stage-pipeline)
5. [GitHub Actions & the Agentic AI review gate](#5-github-actions--the-agentic-ai-review-gate)
6. [Troubleshooting](#6-troubleshooting)

---

## 1. Architecture & project structure

The project follows standard Maven conventions, so Jenkins and GitHub Actions can both compile, test, package and ship the Spring Boot JAR (`la-charreada-webapp-1.0.0.jar`) without wrapper scripts.

```mermaid
flowchart LR
    Repo["GitHub Repo<br/>Java 21 + Web UI"]
    Repo --> J["Jenkins Pipeline<br/>JDK-21 + Maven-3.9"] --> T["Test & Package JAR<br/>JUnit 5 + SHA-256"] --> S3["AWS S3 Bucket<br/>Versioned + Latest"]
    Repo --> GA["GitHub Actions<br/>mvn clean verify"] --> AI["Agentic AI Review<br/>Quality & AppSec Gate"] --> D["S3 & Amazon ECR<br/>JAR + Docker Image"]
```

| Path | Purpose |
|------|---------|
| `pom.xml` | Maven POM for Java 21 (`maven.compiler.release=21`) and Spring Boot 3.3.5 JAR packaging |
| `src/main/java/com/lacharreada/` | `LaCharreadaApplication.java`, serving `/api/health`, `/api/menu` and `/api/orders` |
| `src/main/resources/static/` | Interactive storefront (`index.html`) and food photos in `images/` |
| `src/test/java/com/lacharreada/` | JUnit 5 + MockMvc tests for health, menu filtering and order tax/promo math |
| `Jenkinsfile` | Declarative multi-stage pipeline: `JDK-21`, `Maven-3.9`, JUnit reports, S3 upload, optional Docker build |
| `.github/workflows/ai-review-deploy.yml` | GitHub Actions: Maven verify → AI review → S3/ECR deploy |
| `.github/scripts/ai_code_reviewer.py` | Dependency-free Python script that asks an LLM to score security and quality, and blocks deploys that fail |
| `Dockerfile` | Multi-stage Temurin 21 image, runs as a non-root user with a health check |

---

## 2. Local build & verification (Java 21 + Maven)

**Requirements:** JDK 21 (Temurin or OpenJDK) and Maven 3.9+.

```bash
git clone https://github.com/the-jodingo/la-charreada-webapp.git
cd la-charreada-webapp

java -version          # Confirm JDK 21
mvn -B clean verify    # Compile, run JUnit 5 tests, build the JAR
mvn spring-boot:run    # Open http://localhost:8080
```

To run it in Docker instead:

```bash
docker build -t la-charreada-webapp .
docker run -p 8080:8080 la-charreada-webapp
```

---

## 3. AWS S3, Amazon ECR & IAM setup

**1. Create a versioned S3 bucket.** Versioning, plus the AES-256 server-side encryption the pipelines request on upload, keeps every build immutable and auditable.

```bash
aws s3api create-bucket --bucket la-charreada-artifacts-bucket --region us-east-1
aws s3api put-bucket-versioning --bucket la-charreada-artifacts-bucket \
  --versioning-configuration Status=Enabled
```

**2. Attach a least-privilege IAM policy.** Give the Jenkins IAM user (and the GitHub Actions OIDC role) only `s3:PutObject`, `s3:GetObject` and `s3:ListBucket` on the artifact bucket, plus ECR push permissions if you deploy containers.

**3. Create an Amazon ECR repository** (needed for container deploys):

```bash
aws ecr create-repository --repository-name la-charreada-webapp --region us-east-1
```

---

## 4. Jenkins multi-stage pipeline

Install the **Pipeline: AWS Steps** (or **AWS Credentials**), **Git** and **Docker Pipeline** plugins. Then set up tools and credentials with the exact names the `Jenkinsfile` uses:

| Jenkins setting | Exact name / ID | Configuration |
|-----------------|-----------------|---------------|
| Global Tool: JDK | `JDK-21` | Point `JAVA_HOME` to Temurin / OpenJDK 21 |
| Global Tool: Maven | `Maven-3.9` | Install automatically (3.9.x) or point to a local `MAVEN_HOME` |
| Credentials | `aws-s3-credentials` | Kind: *AWS Credentials* (Access Key ID & Secret Access Key) |
| Job type | Pipeline | *Pipeline script from SCM* → Git → Script Path: `Jenkinsfile` |

**Run it:** choose **Build with Parameters**, pick `DEPLOY_ENV` (`dev`, `staging` or `prod`), confirm `S3_BUCKET` and `AWS_REGION`, and click **Build**.

**Pipeline stages:**

1. Checkout & build metadata (build tag = `<build number>-<git sha>`)
2. Verify JDK 21, Maven and AWS CLI
3. Compile & run unit tests (JUnit reports published)
4. Package the JAR and compute its SHA-256 checksum
5. Generate `build-manifest.json`
6. Upload to S3: a versioned folder plus a `latest` copy
7. *(Optional)* Build the Docker image when `BUILD_DOCKER_IMAGE` is checked

Artifacts land at `s3://<bucket>/la-charreada-webapp/<env>/<build-tag>/` and `.../<env>/latest/`.

---

## 5. GitHub Actions & the Agentic AI review gate

`.github/workflows/ai-review-deploy.yml` runs on every push and pull request to `main`, in three jobs:

1. **Build & Test:** `mvn -B clean verify` on JDK 21; uploads the JAR.
2. **Agentic AI Quality & Security Gate:** runs `ai_code_reviewer.py`.
3. **Deploy to AWS S3 & Amazon ECR:** runs only on a push to `main` **and** only if the AI gate returned `APPROVED`.

### How the AI gate works

`ai_code_reviewer.py` reads the changed Java, HTML, XML, YAML, Python, Dockerfile and Jenkinsfile files and asks an LLM to check them for OWASP Top 10 risks, hardcoded secrets and Java 21 / Spring Boot reliability. If the score is below **75/100** or the verdict is `CHANGES_REQUESTED`, the job fails and deployment is blocked. On pull requests the report is posted as a comment, and it is always saved as the `ai-code-review-report` artifact.

### Required settings

Add these in **GitHub → Settings → Secrets and variables → Actions**:

| Type | Name | Value |
|------|------|-------|
| Secret | `OPENAI_API_KEY` | API key for `ai_code_reviewer.py` |
| Secret | `AWS_ROLE_ARN` | IAM role ARN trusted by GitHub OIDC (`token.actions.githubusercontent.com`) for keyless AWS auth |
| Variable | `S3_BUCKET` | Target bucket, e.g. `la-charreada-artifacts-bucket` |
| Variable *(optional)* | `AI_REVIEW_MODEL` | Model override (default `gpt-4o-mini`) |

> Until `OPENAI_API_KEY` is set, the AI gate fails on purpose and nothing deploys. The build and test job still runs.

---

## 6. Troubleshooting

| Symptom | Fix |
|---------|-----|
| Jenkins fails with `JDK-21 not found` | In *Manage Jenkins → Tools*, make sure the JDK is named exactly `JDK-21` |
| `aws: command not found` on the Jenkins agent | Install AWS CLI v2 on the agent, or run the stage in an `amazon/aws-cli` Docker agent |
| AI review blocks with `Missing OPENAI_API_KEY` | Add `OPENAI_API_KEY` as a repository secret and re-run the workflow |
| S3 `AccessDenied` during upload | Check the IAM policy grants `s3:PutObject` on `arn:aws:s3:::<bucket>/*`, plus KMS permissions if you use KMS encryption |

---

## API endpoints

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/api/health` | Health check (also used by the Docker `HEALTHCHECK`) |
| `GET` | `/api/menu?category=<name>` | Menu items, optionally filtered by category |
| `POST` | `/api/orders` | Place an order (tax and promo calculated) |
| `GET` | `/api/orders/{orderId}` | Look up an order |
