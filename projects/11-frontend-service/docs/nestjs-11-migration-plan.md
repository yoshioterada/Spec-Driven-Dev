# NestJS 11 Migration Plan

_Date: 2025-10-19_  
_Current: NestJS 10.4.20_  
_Target: NestJS 11.1.6_

## Pre-Migration Research

### Breaking Changes Review (NestJS 10 → 11)

1. **Module Metadata Changes**
   - `@Module()` decorator may have stricter validation
   - Review custom module configurations in `*.module.ts` files

2. **Provider Registration**
   - Changes to how providers are resolved and instantiated
   - Verify symbol-based injection tokens still work correctly

3. **Fastify Adapter Updates**
   - Fastify 4.x → 5.x introduces breaking changes
   - Review request/reply object API changes
   - Check custom decorators and guards compatibility

4. **Swagger/OpenAPI**
   - @nestjs/swagger 7.x → 11.x (major version jump)
   - Document builder configuration may need updates
   - Review API decorators and metadata generation

5. **Validation Pipes**
   - class-validator integration changes
   - Review ValidationPipe configuration in main.ts

## Package Upgrade Sequence

### Phase 1: Core Framework
```json
{
  "@nestjs/common": "^11.1.6",
  "@nestjs/core": "^11.1.6",
  "@nestjs/platform-fastify": "^11.1.6"
}
```

### Phase 2: Feature Packages
```json
{
  "@nestjs/config": "^3.3.0",
  "@nestjs/passport": "^11.0.5",
  "@nestjs/axios": "^3.1.3"
}
```

### Phase 3: API Documentation
```json
{
  "@nestjs/swagger": "^11.2.1"
}
```

### Phase 4: Development Tools
```json
{
  "@nestjs/cli": "^11.0.10",
  "@nestjs/schematics": "^11.2.0",
  "@nestjs/testing": "^11.1.6"
}
```

### Phase 5: Runtime Dependencies
```json
{
  "fastify": "^5.6.1",
  "passport": "^0.7.0"
}
```

## Compatibility Matrix

| Package | Current | Target | Notes |
|---------|---------|--------|-------|
| @nestjs/* | 10.4.20 | 11.1.6 | Core framework upgrade |
| @nestjs/swagger | 7.4.2 | 11.2.1 | Major version jump - review docs |
| fastify | 4.28.1 | 5.6.1 | Breaking changes in request/reply API |
| passport | 0.6.0 | 0.7.0 | Check @nestjs/passport peer deps |
| class-validator | 0.14.2 | Keep | Stable, no upgrade needed |
| typescript | 5.4.5 | Keep | Compatible with NestJS 11 |

## Risk Assessment

### High Risk
- **Fastify 5.x migration**: Request/reply object changes may break custom decorators
- **Swagger major version**: DocumentBuilder API changes likely

### Medium Risk
- **Provider instantiation**: Symbol-based DI tokens need verification
- **Module metadata**: Custom modules may need updates

### Low Risk
- **ValidationPipe**: Minimal changes expected
- **JWT strategy**: Should remain compatible

## Validation Plan

### Pre-Upgrade
1. Review NestJS 11 changelog and breaking changes
2. Check Fastify 4→5 migration guide
3. Backup current working state (already committed: 62682c2)

### During Upgrade
1. Upgrade packages incrementally by phase
2. Run `npm run build` after each phase
3. Run `npm test` after each phase
4. Test SSE functionality specifically

### Post-Upgrade
1. Run full test suite with open handle detection
2. Verify OpenAPI documentation generation
3. Test authentication flow end-to-end
4. Check metrics and logging functionality

## Expected Vulnerability Resolution

Current `npm audit` shows 15 vulnerabilities, mostly resolved in NestJS 11:
- `tmp` vulnerability (via @nestjs/cli@11)
- Remaining `validator` issues (should be minimal)

## Rollback Plan

If critical issues emerge:
1. `git reset --hard 62682c2` (current checkpoint)
2. Address blocking issues
3. Retry upgrade incrementally

## Success Criteria

- ✅ All tests pass
- ✅ Build completes successfully  
- ✅ No open handles in test suite
- ✅ OpenAPI docs generate correctly
- ✅ SSE streams work properly
- ✅ Vulnerabilities reduced to <5
- ✅ Performance remains comparable

## Next Actions

1. Create feature branch: `feature/upgrade-nest-v11`
2. Execute Phase 1 (core packages)
3. Validate and iterate through remaining phases