import {
  Controller,
  Get,
  Query,
  Headers,
  Logger,
  HttpCode,
  HttpStatus,
} from '@nestjs/common';
import { ApiTags, ApiOperation, ApiResponse, ApiQuery, ApiBearerAuth } from '@nestjs/swagger';
import { User } from '../auth/user.decorator';
import { SearchService } from './search.service';
import { ProductSearchDto, SearchSuggestionsDto, CategorySearchDto } from './dto/search.dto';

/**
 * Search Controller
 * Provides advanced product search, filtering, and personalization APIs
 * As specified in Section 7.3 of the design document
 */
@ApiTags('Search')
@Controller('api/v1/search')
@ApiBearerAuth()
export class SearchController {
  private readonly logger = new Logger(SearchController.name);

  constructor(private readonly searchService: SearchService) {}

  /**
   * Advanced product search with personalization and faceted filtering
   */
  @Get('products')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({
    summary: 'Advanced product search',
    description: 'Search products with advanced filtering, facets, and personalization',
  })
  @ApiQuery({ name: 'q', required: false, description: 'Search query term' })
  @ApiQuery({ name: 'category', required: false, description: 'Product category filter' })
  @ApiQuery({ name: 'priceMin', required: false, type: Number, description: 'Minimum price filter' })
  @ApiQuery({ name: 'priceMax', required: false, type: Number, description: 'Maximum price filter' })
  @ApiQuery({ name: 'brand', required: false, description: 'Brand filter (comma-separated)' })
  @ApiQuery({ name: 'rating', required: false, type: Number, description: 'Minimum rating filter' })
  @ApiQuery({ name: 'availability', required: false, description: 'Availability filter' })
  @ApiQuery({ name: 'sort', required: false, description: 'Sort order (relevance|price_asc|price_desc|rating|newest)' })
  @ApiQuery({ name: 'page', required: false, type: Number, description: 'Page number (1-based)' })
  @ApiQuery({ name: 'size', required: false, type: Number, description: 'Results per page (max 100)' })
  @ApiQuery({ name: 'facets', required: false, type: Boolean, description: 'Include faceted navigation data' })
  @ApiQuery({ name: 'personalize', required: false, type: Boolean, description: 'Apply personalization' })
  @ApiResponse({
    status: 200,
    description: 'Search results with products, pagination, and facets',
    type: ProductSearchDto,
  })
  async searchProducts(
    @User('sub') userId: string,
    @Query('q') searchTerm?: string,
    @Query('category') category?: string,
    @Query('priceMin') priceMin?: number,
    @Query('priceMax') priceMax?: number,
    @Query('brand') brand?: string,
    @Query('rating') rating?: number,
    @Query('availability') availability?: string,
    @Query('sort') sort: string = 'relevance',
    @Query('page') page: number = 1,
    @Query('size') size: number = 20,
    @Query('facets') includeFacets: boolean = true,
    @Query('personalize') personalize: boolean = true,
    @Headers('Idempotency-Key') idempotencyKey?: string,
  ): Promise<ProductSearchDto> {
    this.logger.log(`Product search request: term="${searchTerm}", category="${category}", user=${userId}`);

    // Validate pagination parameters
    const validatedPage = Math.max(1, page);
    const validatedSize = Math.min(100, Math.max(1, size));

    // Build search parameters
    const searchParams = {
      searchTerm: searchTerm?.trim(),
      category,
      filters: {
        ...(priceMin !== undefined && { priceMin }),
        ...(priceMax !== undefined && { priceMax }),
        ...(brand && { brands: brand.split(',').map(b => b.trim()) }),
        ...(rating !== undefined && { minRating: rating }),
        ...(availability && { availability }),
      },
      sort,
      page: validatedPage,
      size: validatedSize,
      includeFacets,
      personalize,
    };

    return await this.searchService.searchProducts(userId, searchParams, idempotencyKey);
  }

  /**
   * Get search suggestions and autocomplete
   */
  @Get('suggestions')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({
    summary: 'Get search suggestions',
    description: 'Get autocomplete suggestions based on partial search terms',
  })
  @ApiQuery({ name: 'q', required: true, description: 'Partial search term' })
  @ApiQuery({ name: 'limit', required: false, type: Number, description: 'Maximum suggestions (max 20)' })
  @ApiQuery({ name: 'include_categories', required: false, type: Boolean, description: 'Include category suggestions' })
  @ApiQuery({ name: 'include_brands', required: false, type: Boolean, description: 'Include brand suggestions' })
  @ApiResponse({
    status: 200,
    description: 'Search suggestions and autocomplete data',
    type: SearchSuggestionsDto,
  })
  async getSearchSuggestions(
    @User('sub') userId: string,
    @Query('q') query: string,
    @Query('limit') limit: number = 10,
    @Query('include_categories') includeCategories: boolean = true,
    @Query('include_brands') includeBrands: boolean = true,
  ): Promise<SearchSuggestionsDto> {
    this.logger.log(`Search suggestions request: query="${query}", user=${userId}`);

    const validatedLimit = Math.min(20, Math.max(1, limit));

    return await this.searchService.getSearchSuggestions(userId, query, {
      limit: validatedLimit,
      includeCategories,
      includeBrands,
    });
  }

  /**
   * Get product categories with search-friendly navigation
   */
  @Get('categories')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({
    summary: 'Get product categories',
    description: 'Get hierarchical product categories with search counts',
  })
  @ApiQuery({ name: 'parent', required: false, description: 'Parent category ID for subcategories' })
  @ApiQuery({ name: 'search_term', required: false, description: 'Filter categories by search relevance' })
  @ApiQuery({ name: 'include_counts', required: false, type: Boolean, description: 'Include product counts' })
  @ApiResponse({
    status: 200,
    description: 'Product categories with navigation data',
    type: CategorySearchDto,
  })
  async getCategories(
    @User('sub') userId: string,
    @Query('parent') parentId?: string,
    @Query('search_term') searchTerm?: string,
    @Query('include_counts') includeCounts: boolean = true,
  ): Promise<CategorySearchDto> {
    this.logger.log(`Categories request: parent="${parentId}", search="${searchTerm}", user=${userId}`);

    return await this.searchService.getCategories(userId, {
      parentId,
      searchTerm,
      includeCounts,
    });
  }

  /**
   * Get personalized search recommendations
   */
  @Get('recommendations')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({
    summary: 'Get search recommendations',
    description: 'Get personalized search recommendations based on user behavior',
  })
  @ApiQuery({ name: 'context', required: false, description: 'Search context (homepage|category|search_results)' })
  @ApiQuery({ name: 'category', required: false, description: 'Current category context' })
  @ApiQuery({ name: 'limit', required: false, type: Number, description: 'Maximum recommendations (max 20)' })
  @ApiResponse({
    status: 200,
    description: 'Personalized search recommendations',
  })
  async getSearchRecommendations(
    @User('sub') userId: string,
    @Query('context') context: string = 'homepage',
    @Query('category') category?: string,
    @Query('limit') limit: number = 10,
  ) {
    this.logger.log(`Search recommendations request: context="${context}", user=${userId}`);

    const validatedLimit = Math.min(20, Math.max(1, limit));

    return await this.searchService.getSearchRecommendations(userId, {
      context,
      category,
      limit: validatedLimit,
    });
  }

  /**
   * Get trending searches and popular products
   */
  @Get('trending')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({
    summary: 'Get trending searches',
    description: 'Get currently trending search terms and popular products',
  })
  @ApiQuery({ name: 'period', required: false, description: 'Time period (1h|24h|7d|30d)' })
  @ApiQuery({ name: 'category', required: false, description: 'Filter by category' })
  @ApiQuery({ name: 'limit', required: false, type: Number, description: 'Maximum results (max 50)' })
  @ApiResponse({
    status: 200,
    description: 'Trending searches and popular products',
  })
  async getTrendingSearches(
    @User('sub') userId: string,
    @Query('period') period: string = '24h',
    @Query('category') category?: string,
    @Query('limit') limit: number = 20,
  ) {
    this.logger.log(`Trending searches request: period="${period}", user=${userId}`);

    const validatedLimit = Math.min(50, Math.max(1, limit));

    return await this.searchService.getTrendingSearches(userId, {
      period,
      category,
      limit: validatedLimit,
    });
  }
}