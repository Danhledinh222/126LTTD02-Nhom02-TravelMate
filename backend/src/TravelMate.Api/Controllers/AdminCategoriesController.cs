using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using TravelMate.Api.Authorization;
using TravelMate.Api.DTOs.Admin;
using TravelMate.Api.Services;

namespace TravelMate.Api.Controllers;

[ApiController]
[Route("api/admin/categories")]
[Authorize(Policy = AdminRequirement.PolicyName)]
[ResponseCache(Location = ResponseCacheLocation.None, NoStore = true)]
public sealed class AdminCategoriesController(AdminCategoryService categories) : ControllerBase
{
    [HttpGet]
    public Task<List<AdminCategoryResponse>> List(CancellationToken ct) => categories.ListAsync(ct);

    [HttpGet("{code}")]
    public Task<AdminCategoryResponse> Get(string code, CancellationToken ct) => categories.GetAsync(code, ct);

    [HttpPost]
    public async Task<ActionResult<AdminCategoryResponse>> Create(CreateAdminCategoryRequest request, CancellationToken ct)
    {
        var created = await categories.CreateAsync(request, ct);
        return CreatedAtAction(nameof(Get), new { code = created.Code }, created);
    }

    [HttpPut("{code}")]
    public Task<AdminCategoryResponse> Update(string code, UpdateAdminCategoryRequest request, CancellationToken ct) =>
        categories.UpdateAsync(code, request, ct);

    [HttpPut("{code}/visibility")]
    public Task<AdminCategoryResponse> SetVisibility(string code, SetAdminCategoryVisibilityRequest request, CancellationToken ct) =>
        categories.VisibilityAsync(code, request, ct);

    [HttpDelete("{code}")]
    public async Task<IActionResult> Delete(string code, [FromQuery] Guid? version, CancellationToken ct)
    {
        await categories.DeleteAsync(code, version, ct);
        return NoContent();
    }
}
