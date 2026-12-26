using Amazon.CDK;
using Amazon.CDK.AWS.CloudFront;
using Amazon.CDK.AWS.CloudFront.Origins;
using Amazon.CDK.AWS.CertificateManager;
using Amazon.CDK.AWS.Route53;
using Amazon.CDK.AWS.Route53.Targets;
using Amazon.CDK.AWS.S3;
using Constructs;
using System.Collections.Generic;

namespace ShumelaHire.Infra;

public class ShumelaHireFrontendStack : Stack
{
    public Bucket FrontendBucket { get; }
    public Distribution Distribution { get; }

    public ShumelaHireFrontendStack(Construct scope, string id, EnvironmentConfig config,
        ShumelaHireServerlessStack serverless, IStackProps? props = null) : base(scope, id, props)
    {
        AddDependency(serverless);
        var prefix = config.Prefix;

        var frontendDomain = config.EnvironmentName == "prod"
            ? config.DomainName
            : $"{config.EnvironmentName}.{config.DomainName}";

        // ── S3 Bucket for static frontend assets ─────────────────────────────
        FrontendBucket = new Bucket(this, "FrontendBucket", new BucketProps
        {
            BucketName = $"{prefix}-frontend",
            Encryption = BucketEncryption.S3_MANAGED,
            BlockPublicAccess = BlockPublicAccess.BLOCK_ALL,
            RemovalPolicy = config.IsProduction ? RemovalPolicy.RETAIN : RemovalPolicy.DESTROY,
            AutoDeleteObjects = !config.IsProduction
        });

        // ── Origin Access Control for CloudFront → S3 ────────────────────────
        var oac = new CfnOriginAccessControl(this, "FrontendOAC", new CfnOriginAccessControlProps
        {
            OriginAccessControlConfig = new CfnOriginAccessControl.OriginAccessControlConfigProperty
            {
                Name = $"{prefix}-frontend-oac",
                OriginAccessControlOriginType = "s3",
                SigningBehavior = "always",
                SigningProtocol = "sigv4"
            }
        });

        // ── CloudFront Function: rewrite extensionless URLs to .html ─────────
        // Next.js static export generates dashboard.html, admin/permissions.html,
        // etc. Without this rewrite, S3 returns 403 for /dashboard and the error
        // response fallback serves /index.html (the marketing page).
        var urlRewriteFn = new Function(this, "UrlRewriteFunction", new FunctionProps
        {
            FunctionName = $"{config.Prefix}-url-rewrite",
            Comment = "Appends .html to extensionless paths so S3 can find Next.js static export files",
            Code = FunctionCode.FromInline(@"
function handler(event) {
    var request = event.request;
    var uri = request.uri;

    // Root path — DefaultRootObject handles /index.html
    if (uri === '/') return request;

    // Skip files that already have an extension (.js, .css, .png, etc.)
    if (uri.includes('.')) return request;

    // Strip trailing slash then append .html
    if (uri.endsWith('/')) uri = uri.slice(0, -1);
    request.uri = uri + '.html';

    return request;
}
")
        });

        // ── CloudFront Function: SPA fallback for S3 origin only ────────────
        // When S3 returns 403/404 (missing .html file), redirect to root.
        // This replaces the distribution-level ErrorResponses which also
        // intercepted API 403/404 responses, breaking JSON error handling.
        var spaFallbackFn = new Function(this, "SpaFallbackFunction", new FunctionProps
        {
            FunctionName = $"{config.Prefix}-spa-fallback",
            Comment = "Redirects S3 403/404 to root for SPA routing (does not affect /api/* behavior)",
            Code = FunctionCode.FromInline(@"
function handler(event) {
    var response = event.response;
    var request = event.request;
    var status = response.statusCode;
    if (status === 403 || status === 404) {
        var uri = request.uri;
        var isPage = !uri.includes('.') || uri.endsWith('.html');
        if (isPage) {
            response.statusCode = 302;
            response.statusDescription = 'Found';
            response.headers['location'] = { value: '/' };
        }
    }
    return response;
}
")
        });

        // ── CloudFront Function: inject X-Tenant-Id from subdomain ─────────
        var tenantHeaderFn = new Function(this, "TenantHeaderFunction", new FunctionProps
        {
            FunctionName = $"{config.Prefix}-tenant-header",
            Comment = "Extracts tenant subdomain from Host and sets X-Tenant-Id header",
            Code = FunctionCode.FromInline(@"
function handler(event) {
    var request = event.request;
    var host = request.headers.host ? request.headers.host.value : '';
    var parts = host.split('.');
    var envPrefixes = { dev:1, ppe:1, staging:1, qa:1, sandbox:1, sbx:1 };
    if (parts.length >= 4 && !envPrefixes[parts[0]]) {
        request.headers['x-tenant-id'] = { value: parts[0] };
    }
    return request;
}
")
        });

        // ── CloudFront Function: rewrite /jobs/<slug> to the static shell ───
        // Next.js static export only pre-renders one placeholder job detail
        // page (slug "_"); real slugs don't exist as S3 objects, so without
        // this every /jobs/<slug> URL 404s/403s straight from S3. The
        // response-side SpaFallbackFunction can't fix this up: CloudFront
        // skips viewer-response functions entirely whenever the origin
        // returns a 400+ status. So instead this runs on viewer-request,
        // before S3 is ever hit, and unconditionally serves the shell — the
        // page then reads the real slug from the browser URL and fetches the
        // job client-side (see IDCJobDetailClient).
        var jobsDetailRewriteFn = new Function(this, "JobsDetailRewriteFunction", new FunctionProps
        {
            FunctionName = $"{config.Prefix}-jobs-detail-rewrite",
            Comment = "Rewrites /jobs/<slug> to the static job-detail shell so S3 always has the object",
            Code = FunctionCode.FromInline(@"
function handler(event) {
    var request = event.request;
    var uri = request.uri;
    // Only rewrite page requests (no extension, or already .html). Leaves
    // any other asset-like request under /jobs/* (e.g. RSC prefetch
    // payloads) untouched instead of corrupting it with HTML content.
    var isPage = uri.indexOf('.') === -1 || uri.slice(-5) === '.html';
    if (isPage) {
        request.uri = '/jobs/_.html';
    }
    return request;
}
")
        });

        // ── CloudFront Function: rewrite /requisitions/<id> to the static shell
        // Same issue and same fix as JobsDetailRewriteFunction above, on a
        // different route: /requisitions/[id] only pre-renders one placeholder
        // ("_"), so any real requisition id 403s straight from S3 on a direct
        // load or refresh (in-app client-side navigation never hits this,
        // since it never issues a real HTTP request for the new path).
        // Unlike /jobs/*, this behavior's path pattern also covers
        // /requisitions/new — a real static page, not a dynamic id — so that
        // one case is special-cased to the normal extensionless->.html
        // rewrite instead (this behavior doesn't run the default behavior's
        // UrlRewriteFunction, so it has to handle that itself).
        var requisitionsDetailRewriteFn = new Function(this, "RequisitionsDetailRewriteFunction", new FunctionProps
        {
            FunctionName = $"{config.Prefix}-requisitions-detail-rewrite",
            Comment = "Rewrites /requisitions/<id> to the static shell so S3 always has the object",
            Code = FunctionCode.FromInline(@"
function handler(event) {
    var request = event.request;
    var uri = request.uri;

    // /requisitions/new is a real static page, not a dynamic [id].
    if (uri === '/requisitions/new' || uri.indexOf('/requisitions/new/') === 0) {
        if (uri.indexOf('.') === -1) {
            if (uri.endsWith('/')) uri = uri.slice(0, -1);
            request.uri = uri + '.html';
        }
        return request;
    }

    // /requisitions/<id>/compare — a second dynamic page nested under [id]
    // (register #115's candidate comparison), pre-rendered at the same
    // single-placeholder convention: /requisitions/_/compare.html. Checked
    // before the generic [id] fallback below, which would otherwise rewrite
    // this straight to the detail-page shell instead — not a 403, but the
    // wrong page served with no error at all. No regex: CloudFront Functions'
    // runtime doesn't support it, so this is plain string slicing like every
    // other rewrite in this file.
    var afterRequisitions = uri.indexOf('/requisitions/') === 0 ? uri.slice('/requisitions/'.length) : null;
    if (afterRequisitions !== null) {
        var idSlash = afterRequisitions.indexOf('/');
        if (idSlash !== -1) {
            var afterId = afterRequisitions.slice(idSlash + 1);
            if (afterId.indexOf('.') !== -1) afterId = afterId.slice(0, afterId.indexOf('.'));
            if (afterId.endsWith('/')) afterId = afterId.slice(0, -1);
            if (afterId === 'compare') {
                request.uri = '/requisitions/_/compare.html';
                return request;
            }
        }
    }

    // Everything else under /requisitions/* is the [id] detail page — only
    // one placeholder (""_"") was ever pre-rendered, so always serve it.
    var isPage = uri.indexOf('.') === -1 || uri.slice(-5) === '.html';
    if (isPage) {
        request.uri = '/requisitions/_.html';
    }
    return request;
}
")
        });

        // ── CloudFront Function: rewrite /job-postings/<id> to the shell ────
        // Same issue and same fix as RequisitionsDetailRewriteFunction above:
        // /job-postings/[id] only pre-renders one placeholder ("_"), so any
        // real posting id 403s straight from S3 on a direct load or refresh.
        // Like /requisitions/*, this behavior's path pattern also covers a
        // real static page — /job-postings/new — so that one case is
        // special-cased to the normal extensionless->.html rewrite instead.
        var jobPostingsDetailRewriteFn = new Function(this, "JobPostingsDetailRewriteFunction", new FunctionProps
        {
            FunctionName = $"{config.Prefix}-job-postings-detail-rewrite",
            Comment = "Rewrites /job-postings/<id> to the static shell so S3 always has the object",
            Code = FunctionCode.FromInline(@"
function handler(event) {
    var request = event.request;
    var uri = request.uri;

    // /job-postings/new is a real static page, not a dynamic [id].
    if (uri === '/job-postings/new' || uri.indexOf('/job-postings/new/') === 0) {
        if (uri.indexOf('.') === -1) {
            if (uri.endsWith('/')) uri = uri.slice(0, -1);
            request.uri = uri + '.html';
        }
        return request;
    }

    // Everything else under /job-postings/* is the [id] detail page — only
    // one placeholder (""_"") was ever pre-rendered, so always serve it.
    var isPage = uri.indexOf('.') === -1 || uri.slice(-5) === '.html';
    if (isPage) {
        request.uri = '/job-postings/_.html';
    }
    return request;
}
")
        });

        // ── CloudFront Function: rewrite /apply/<id> to the static shell ────
        // Same issue and same fix as JobsDetailRewriteFunction above:
        // /apply/[requisitionId] only pre-renders one placeholder ("_"), so
        // any real id 403s straight from S3 on a direct load or refresh.
        // No sibling static pages under /apply/*, so no special-casing needed.
        var applyRewriteFn = new Function(this, "ApplyRewriteFunction", new FunctionProps
        {
            FunctionName = $"{config.Prefix}-apply-rewrite",
            Comment = "Rewrites /apply/<id> to the static shell so S3 always has the object",
            Code = FunctionCode.FromInline(@"
function handler(event) {
    var request = event.request;
    var uri = request.uri;
    var isPage = uri.indexOf('.') === -1 || uri.slice(-5) === '.html';
    if (isPage) {
        request.uri = '/apply/_.html';
    }
    return request;
}
")
        });

        // ── CloudFront Function: rewrite /reference-check/<token> to the shell ──
        // Same issue and same fix as ApplyRewriteFunction above: /reference-check/[token] only
        // pre-renders one placeholder, so any real token 403s straight from S3 on a direct load
        // (which is exactly how a referee reaches this page — from an emailed link, not
        // in-app navigation). Register #82. No sibling static pages under /reference-check/*.
        var referenceCheckRewriteFn = new Function(this, "ReferenceCheckRewriteFunction", new FunctionProps
        {
            FunctionName = $"{config.Prefix}-reference-check-rewrite",
            Comment = "Rewrites /reference-check/<token> to the static shell so S3 always has the object",
            Code = FunctionCode.FromInline(@"
function handler(event) {
    var request = event.request;
    var uri = request.uri;
    var isPage = uri.indexOf('.') === -1 || uri.slice(-5) === '.html';
    if (isPage) {
        request.uri = '/reference-check/_.html';
    }
    return request;
}
")
        });

        // ── CloudFront Function: rewrite /internal/apply/<id> to the shell ──
        // Same fix, for the authenticated internal application flow that
        // /apply/<id> redirects to after login.
        var internalApplyRewriteFn = new Function(this, "InternalApplyRewriteFunction", new FunctionProps
        {
            FunctionName = $"{config.Prefix}-internal-apply-rewrite",
            Comment = "Rewrites /internal/apply/<id> to the static shell so S3 always has the object",
            Code = FunctionCode.FromInline(@"
function handler(event) {
    var request = event.request;
    var uri = request.uri;
    var isPage = uri.indexOf('.') === -1 || uri.slice(-5) === '.html';
    if (isPage) {
        request.uri = '/internal/apply/_.html';
    }
    return request;
}
")
        });

        // ── CloudFront Function: rewrite /internal/jobs/<id> to the shell ───
        // Same issue and same fix as RequisitionsDetailRewriteFunction above:
        // /internal/jobs/[id] only pre-renders one placeholder ("_"), so any
        // real job id 403s straight from S3 on a direct load or refresh.
        // Unlike /requisitions/*, there's no sibling static page under
        // /internal/jobs/* to special-case — bare /internal/jobs (the list
        // page) stays on the default behavior since this pattern only
        // matches paths with something after /internal/jobs/.
        var internalJobsDetailRewriteFn = new Function(this, "InternalJobsDetailRewriteFunction", new FunctionProps
        {
            FunctionName = $"{config.Prefix}-internal-jobs-detail-rewrite",
            Comment = "Rewrites /internal/jobs/<id> to the static shell so S3 always has the object",
            Code = FunctionCode.FromInline(@"
function handler(event) {
    var request = event.request;
    var uri = request.uri;
    var isPage = uri.indexOf('.') === -1 || uri.slice(-5) === '.html';
    if (isPage) {
        request.uri = '/internal/jobs/_.html';
    }
    return request;
}
")
        });

        // ── CloudFront Function: rewrite /candidate/jobs/<id> to the shell ──
        // Same issue and fix as InternalApplyRewriteFunction/JobsDetailRewrite
        // Function above: /candidate/jobs/[id] only pre-renders one
        // placeholder ("_"), so any real job id 403s straight from S3 on a
        // direct load or refresh. This is the in-app job detail page Browse
        // Jobs' "View Details" links to (kept inside the authenticated app
        // shell rather than sending an Applicant out to the public /jobs
        // marketing site). No sibling static page under /candidate/jobs/* to
        // special-case — bare /candidate/jobs (the list page) stays on the
        // default behavior.
        var candidateJobsDetailRewriteFn = new Function(this, "CandidateJobsDetailRewriteFunction", new FunctionProps
        {
            FunctionName = $"{config.Prefix}-candidate-jobs-detail-rewrite",
            Comment = "Rewrites /candidate/jobs/<id> to the static shell so S3 always has the object",
            Code = FunctionCode.FromInline(@"
function handler(event) {
    var request = event.request;
    var uri = request.uri;
    var isPage = uri.indexOf('.') === -1 || uri.slice(-5) === '.html';
    if (isPage) {
        request.uri = '/candidate/jobs/_.html';
    }
    return request;
}
")
        });

        // ── CloudFront Function: rewrite /applications/<id> to the shell ────
        // Same issue and fix as RequisitionsDetailRewriteFunction above:
        // /applications/[id] only pre-renders one placeholder ("_"), so any
        // real application id 403s straight from S3 on a direct load or
        // refresh. Unlike /apply/* or /candidate/jobs/*, this behavior's
        // path pattern also covers /applications/manage — a real static
        // page, not a dynamic id — so that one case is special-cased to the
        // normal extensionless->.html rewrite instead (this behavior doesn't
        // run the default behavior's UrlRewriteFunction, so it has to
        // handle that itself).
        var applicationsDetailRewriteFn = new Function(this, "ApplicationsDetailRewriteFunction", new FunctionProps
        {
            FunctionName = $"{config.Prefix}-applications-detail-rewrite",
            Comment = "Rewrites /applications/<id> to the static shell so S3 always has the object",
            Code = FunctionCode.FromInline(@"
function handler(event) {
    var request = event.request;
    var uri = request.uri;

    // /applications/manage is a real static page, not a dynamic [id].
    if (uri === '/applications/manage' || uri.indexOf('/applications/manage/') === 0) {
        if (uri.indexOf('.') === -1) {
            if (uri.endsWith('/')) uri = uri.slice(0, -1);
            request.uri = uri + '.html';
        }
        return request;
    }

    // Everything else under /applications/* is the [id] detail page — only
    // one placeholder (""_"") was ever pre-rendered, so always serve it.
    var isPage = uri.indexOf('.') === -1 || uri.slice(-5) === '.html';
    if (isPage) {
        request.uri = '/applications/_.html';
    }
    return request;
}
")
        });

        // ── CloudFront Function: rewrite /interviews/<id> to the shell ──────
        // Same issue and fix as ApplicationsDetailRewriteFunction above:
        // /interviews/[id] (register #106) only pre-renders one placeholder
        // ("_"), so a real interview id 403s straight from S3 on a direct
        // load or refresh. This behavior's path pattern also covers
        // /interviews/schedule — a real static page, not a dynamic id — so
        // that one case is special-cased to the normal extensionless->.html
        // rewrite instead (this behavior doesn't run the default behavior's
        // UrlRewriteFunction, so it has to handle that itself).
        var interviewsDetailRewriteFn = new Function(this, "InterviewsDetailRewriteFunction", new FunctionProps
        {
            FunctionName = $"{config.Prefix}-interviews-detail-rewrite",
            Comment = "Rewrites /interviews/<id> to the static shell so S3 always has the object",
            Code = FunctionCode.FromInline(@"
function handler(event) {
    var request = event.request;
    var uri = request.uri;

    // /interviews/schedule is a real static page, not a dynamic [id].
    if (uri === '/interviews/schedule' || uri.indexOf('/interviews/schedule/') === 0) {
        if (uri.indexOf('.') === -1) {
            if (uri.endsWith('/')) uri = uri.slice(0, -1);
            request.uri = uri + '.html';
        }
        return request;
    }

    // Everything else under /interviews/* is the [id] detail page — only
    // one placeholder (""_"") was ever pre-rendered, so always serve it.
    var isPage = uri.indexOf('.') === -1 || uri.slice(-5) === '.html';
    if (isPage) {
        request.uri = '/interviews/_.html';
    }
    return request;
}
")
        });

        // ── API Gateway HTTP API Origin ──────────────────────────────────────
        var apiUrl = $"{serverless.HttpApi.Ref}.execute-api.{config.Region}.amazonaws.com";
        var apiOrigin = new HttpOrigin(apiUrl, new HttpOriginProps
        {
            ProtocolPolicy = OriginProtocolPolicy.HTTPS_ONLY
        });

        // ── S3 Origin (using L1 construct for OAC) ───────────────────────────
        var s3Origin = S3BucketOrigin.WithOriginAccessControl(FrontendBucket);

        // ── CloudFront Distribution ──────────────────────────────────────────
        var distributionProps = new DistributionProps
        {
            // Default behavior → S3 static frontend (SPA)
            DefaultBehavior = new BehaviorOptions
            {
                Origin = s3Origin,
                ViewerProtocolPolicy = ViewerProtocolPolicy.REDIRECT_TO_HTTPS,
                Compress = true,
                CachePolicy = CachePolicy.CACHING_OPTIMIZED,
                AllowedMethods = AllowedMethods.ALLOW_GET_HEAD_OPTIONS,
                FunctionAssociations = new[]
                {
                    new FunctionAssociation
                    {
                        Function = urlRewriteFn,
                        EventType = FunctionEventType.VIEWER_REQUEST
                    },
                    new FunctionAssociation
                    {
                        Function = spaFallbackFn,
                        EventType = FunctionEventType.VIEWER_RESPONSE
                    }
                }
            },
            DefaultRootObject = "index.html",
            AdditionalBehaviors = new Dictionary<string, IBehaviorOptions>
            {
                // Static assets → long cache (immutable JS/CSS from Next.js build)
                ["/_next/static/*"] = new BehaviorOptions
                {
                    Origin = s3Origin,
                    ViewerProtocolPolicy = ViewerProtocolPolicy.REDIRECT_TO_HTTPS,
                    Compress = true,
                    CachePolicy = CachePolicy.CACHING_OPTIMIZED,
                    AllowedMethods = AllowedMethods.ALLOW_GET_HEAD_OPTIONS
                },
                // API pass-through → API Gateway HTTP API
                ["/api/*"] = new BehaviorOptions
                {
                    Origin = apiOrigin,
                    ViewerProtocolPolicy = ViewerProtocolPolicy.REDIRECT_TO_HTTPS,
                    CachePolicy = CachePolicy.CACHING_DISABLED,
                    OriginRequestPolicy = OriginRequestPolicy.ALL_VIEWER_EXCEPT_HOST_HEADER,
                    AllowedMethods = AllowedMethods.ALLOW_ALL,
                    FunctionAssociations = new[]
                    {
                        new FunctionAssociation
                        {
                            Function = tenantHeaderFn,
                            EventType = FunctionEventType.VIEWER_REQUEST
                        }
                    }
                },
                // Job detail pages → always serve the static shell; the real
                // slug is resolved and fetched client-side (see comment above
                // on JobsDetailRewriteFunction). Does not affect bare /jobs
                // (the list page), which stays on the default behavior.
                ["/jobs/*"] = new BehaviorOptions
                {
                    Origin = s3Origin,
                    ViewerProtocolPolicy = ViewerProtocolPolicy.REDIRECT_TO_HTTPS,
                    Compress = true,
                    CachePolicy = CachePolicy.CACHING_OPTIMIZED,
                    AllowedMethods = AllowedMethods.ALLOW_GET_HEAD_OPTIONS,
                    FunctionAssociations = new[]
                    {
                        new FunctionAssociation
                        {
                            Function = jobsDetailRewriteFn,
                            EventType = FunctionEventType.VIEWER_REQUEST
                        }
                    }
                },
                // Requisition detail pages → same technique, see comment above
                // on RequisitionsDetailRewriteFunction. Does not affect bare
                // /requisitions or /requisitions/new, which stay on the
                // default behavior.
                ["/requisitions/*"] = new BehaviorOptions
                {
                    Origin = s3Origin,
                    ViewerProtocolPolicy = ViewerProtocolPolicy.REDIRECT_TO_HTTPS,
                    Compress = true,
                    CachePolicy = CachePolicy.CACHING_OPTIMIZED,
                    AllowedMethods = AllowedMethods.ALLOW_GET_HEAD_OPTIONS,
                    FunctionAssociations = new[]
                    {
                        new FunctionAssociation
                        {
                            Function = requisitionsDetailRewriteFn,
                            EventType = FunctionEventType.VIEWER_REQUEST
                        }
                    }
                },
                // Job posting approval/publishing record → same technique, see
                // comment above on JobPostingsDetailRewriteFunction. Does not
                // affect bare /job-postings or /job-postings/new, which stay on
                // the default behavior.
                ["/job-postings/*"] = new BehaviorOptions
                {
                    Origin = s3Origin,
                    ViewerProtocolPolicy = ViewerProtocolPolicy.REDIRECT_TO_HTTPS,
                    Compress = true,
                    CachePolicy = CachePolicy.CACHING_OPTIMIZED,
                    AllowedMethods = AllowedMethods.ALLOW_GET_HEAD_OPTIONS,
                    FunctionAssociations = new[]
                    {
                        new FunctionAssociation
                        {
                            Function = jobPostingsDetailRewriteFn,
                            EventType = FunctionEventType.VIEWER_REQUEST
                        }
                    }
                },
                // Public apply-redirect page → same technique.
                ["/apply/*"] = new BehaviorOptions
                {
                    Origin = s3Origin,
                    ViewerProtocolPolicy = ViewerProtocolPolicy.REDIRECT_TO_HTTPS,
                    Compress = true,
                    CachePolicy = CachePolicy.CACHING_OPTIMIZED,
                    AllowedMethods = AllowedMethods.ALLOW_GET_HEAD_OPTIONS,
                    FunctionAssociations = new[]
                    {
                        new FunctionAssociation
                        {
                            Function = applyRewriteFn,
                            EventType = FunctionEventType.VIEWER_REQUEST
                        }
                    }
                },
                // Referee-facing self-service reference check (register #82) → same technique.
                // No AuthProvider/TenantProvider gate on this route (it lives outside the (app)
                // route group entirely, by design — see ReferenceCheckPage's own comment); this
                // behavior only solves the direct-load-404 problem, nothing auth-related.
                ["/reference-check/*"] = new BehaviorOptions
                {
                    Origin = s3Origin,
                    ViewerProtocolPolicy = ViewerProtocolPolicy.REDIRECT_TO_HTTPS,
                    Compress = true,
                    CachePolicy = CachePolicy.CACHING_OPTIMIZED,
                    AllowedMethods = AllowedMethods.ALLOW_GET_HEAD_OPTIONS,
                    FunctionAssociations = new[]
                    {
                        new FunctionAssociation
                        {
                            Function = referenceCheckRewriteFn,
                            EventType = FunctionEventType.VIEWER_REQUEST
                        }
                    }
                },
                // Internal (authenticated) application flow → same technique.
                ["/internal/apply/*"] = new BehaviorOptions
                {
                    Origin = s3Origin,
                    ViewerProtocolPolicy = ViewerProtocolPolicy.REDIRECT_TO_HTTPS,
                    Compress = true,
                    CachePolicy = CachePolicy.CACHING_OPTIMIZED,
                    AllowedMethods = AllowedMethods.ALLOW_GET_HEAD_OPTIONS,
                    FunctionAssociations = new[]
                    {
                        new FunctionAssociation
                        {
                            Function = internalApplyRewriteFn,
                            EventType = FunctionEventType.VIEWER_REQUEST
                        }
                    }
                },
                // Internal job detail pages → same technique, see comment
                // above on InternalJobsDetailRewriteFunction. Does not affect
                // bare /internal/jobs (the list page), which stays on the
                // default behavior.
                ["/internal/jobs/*"] = new BehaviorOptions
                {
                    Origin = s3Origin,
                    ViewerProtocolPolicy = ViewerProtocolPolicy.REDIRECT_TO_HTTPS,
                    Compress = true,
                    CachePolicy = CachePolicy.CACHING_OPTIMIZED,
                    AllowedMethods = AllowedMethods.ALLOW_GET_HEAD_OPTIONS,
                    FunctionAssociations = new[]
                    {
                        new FunctionAssociation
                        {
                            Function = internalJobsDetailRewriteFn,
                            EventType = FunctionEventType.VIEWER_REQUEST
                        }
                    }
                },
                // Browse Jobs' in-app detail page → same technique, see
                // comment above on CandidateJobsDetailRewriteFunction. Does
                // not affect bare /candidate/jobs (the list page), which
                // stays on the default behavior.
                ["/candidate/jobs/*"] = new BehaviorOptions
                {
                    Origin = s3Origin,
                    ViewerProtocolPolicy = ViewerProtocolPolicy.REDIRECT_TO_HTTPS,
                    Compress = true,
                    CachePolicy = CachePolicy.CACHING_OPTIMIZED,
                    AllowedMethods = AllowedMethods.ALLOW_GET_HEAD_OPTIONS,
                    FunctionAssociations = new[]
                    {
                        new FunctionAssociation
                        {
                            Function = candidateJobsDetailRewriteFn,
                            EventType = FunctionEventType.VIEWER_REQUEST
                        }
                    }
                },
                // Application detail pages → same technique, see comment
                // above on ApplicationsDetailRewriteFunction. Does not
                // affect bare /applications or /applications/manage, which
                // stay on the default behavior.
                ["/applications/*"] = new BehaviorOptions
                {
                    Origin = s3Origin,
                    ViewerProtocolPolicy = ViewerProtocolPolicy.REDIRECT_TO_HTTPS,
                    Compress = true,
                    CachePolicy = CachePolicy.CACHING_OPTIMIZED,
                    AllowedMethods = AllowedMethods.ALLOW_GET_HEAD_OPTIONS,
                    FunctionAssociations = new[]
                    {
                        new FunctionAssociation
                        {
                            Function = applicationsDetailRewriteFn,
                            EventType = FunctionEventType.VIEWER_REQUEST
                        }
                    }
                },
                // Interview detail pages → same technique, see comment above
                // on InterviewsDetailRewriteFunction. Does not affect bare
                // /interviews, which stays on the default behavior.
                ["/interviews/*"] = new BehaviorOptions
                {
                    Origin = s3Origin,
                    ViewerProtocolPolicy = ViewerProtocolPolicy.REDIRECT_TO_HTTPS,
                    Compress = true,
                    CachePolicy = CachePolicy.CACHING_OPTIMIZED,
                    AllowedMethods = AllowedMethods.ALLOW_GET_HEAD_OPTIONS,
                    FunctionAssociations = new[]
                    {
                        new FunctionAssociation
                        {
                            Function = interviewsDetailRewriteFn,
                            EventType = FunctionEventType.VIEWER_REQUEST
                        }
                    }
                }
            },
            MinimumProtocolVersion = SecurityPolicyProtocol.TLS_V1_2_2021,
            HttpVersion = HttpVersion.HTTP2_AND_3
        };

        // Add custom domain and certificate if available
        if (!string.IsNullOrEmpty(config.CertificateArn))
        {
            var domainNames = new List<string> { frontendDomain };

            if (config.EnvironmentName == "prod")
            {
                domainNames.Add($"*.{config.DomainName}");
            }
            // Tenant subdomains (idc, uthukela, etc.) are served from the prod
            // distribution via the *.shumelahire.co.za wildcard. Dev only serves
            // its own apex (dev.shumelahire.co.za).

            distributionProps.DomainNames = domainNames.ToArray();

            var certArn = !string.IsNullOrEmpty(config.WildcardCertificateArn)
                ? config.WildcardCertificateArn
                : config.CertificateArn;
            distributionProps.Certificate = Certificate.FromCertificateArn(
                this, "Certificate", certArn);
        }

        Distribution = new Distribution(this, "Distribution", distributionProps);

        // Grant CloudFront OAC access to S3 bucket
        FrontendBucket.AddToResourcePolicy(new Amazon.CDK.AWS.IAM.PolicyStatement(
            new Amazon.CDK.AWS.IAM.PolicyStatementProps
            {
                Effect = Amazon.CDK.AWS.IAM.Effect.ALLOW,
                Principals = new[] { new Amazon.CDK.AWS.IAM.ServicePrincipal("cloudfront.amazonaws.com") },
                Actions = new[] { "s3:GetObject" },
                Resources = new[] { $"{FrontendBucket.BucketArn}/*" },
                Conditions = new Dictionary<string, object>
                {
                    ["StringEquals"] = new Dictionary<string, string>
                    {
                        ["AWS:SourceArn"] = $"arn:aws:cloudfront::{this.Account}:distribution/{Distribution.DistributionId}"
                    }
                }
            }));

        // ── Route 53 (only if certificate is provided) ──────────────────────
        if (!string.IsNullOrEmpty(config.CertificateArn))
        {
            var hostedZone = HostedZone.FromLookup(this, "HostedZone", new HostedZoneProviderProps
            {
                DomainName = config.HostedZoneName
            });

            new ARecord(this, "FrontendDnsRecord", new ARecordProps
            {
                Zone = hostedZone,
                RecordName = frontendDomain,
                Target = RecordTarget.FromAlias(new CloudFrontTarget(Distribution))
            });

            if (config.EnvironmentName == "prod")
            {
                new ARecord(this, "WildcardDnsRecord", new ARecordProps
                {
                    Zone = hostedZone,
                    RecordName = $"*.{config.DomainName}",
                    Target = RecordTarget.FromAlias(new CloudFrontTarget(Distribution))
                });
            }
        }

        // ── CfnOutputs ──────────────────────────────────────────────────────
        new CfnOutput(this, "FrontendBucketName", new CfnOutputProps
        {
            Value = FrontendBucket.BucketName,
            ExportName = $"{prefix}-FrontendBucketName"
        });
        new CfnOutput(this, "DistributionId", new CfnOutputProps
        {
            Value = Distribution.DistributionId,
            ExportName = $"{prefix}-DistributionId"
        });
        new CfnOutput(this, "DistributionDomainName", new CfnOutputProps
        {
            Value = Distribution.DistributionDomainName,
            ExportName = $"{prefix}-DistributionDomainName"
        });
        new CfnOutput(this, "FrontendUrl", new CfnOutputProps
        {
            Value = !string.IsNullOrEmpty(config.CertificateArn)
                ? $"https://{frontendDomain}"
                : $"https://{Distribution.DistributionDomainName}"
        });
    }
}
