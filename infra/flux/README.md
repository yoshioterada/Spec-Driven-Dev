# FluxCD Manifests

These manifests provide a starting point for deploying the Authentication Service into a development Kubernetes cluster managed by FluxCD.

## Structure

- `authentication-service/base`: Namespace, Deployment, and Service definitions with environment variable placeholders sourced from a sealed secret.
- `authentication-service/overlays/dev`: Development overlay that references the base resources and provides sample (non-production) secret values.

## Usage

1. Configure your Flux deployment to reconcile the `infra/flux/authentication-service/overlays/dev` kustomization.
2. Replace the sample secret values with environment-specific credentials, ideally using SealedSecrets or another secret management solution before committing.
3. Update the container image tag (`skishopacr6.azurecr.io/authentication-service:0.1.1`) once CI publishes a versioned artifact.

> **Security Note:** The provided secret manifest is for illustrative purposes and must be replaced with encrypted or externally managed secrets before promotion beyond local development environments.
