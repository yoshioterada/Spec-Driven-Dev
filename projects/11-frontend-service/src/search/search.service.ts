import { Injectable, Logger, Inject } from '@nestjs/common';
import { EdgeCacheRepository } from '../cache/edge-cache.repository';
import {
  ICatalogClient,
  IAIAdviseClient,
  IUserClient,
} from '../clients/downstream-client.interface';
import {
  CATALOG_CLIENT_TOKEN,
  AI_ADVISE_CLIENT_TOKEN,
  USER_CLIENT_TOKEN,
} from '../clients/downstream-client.tokens';
import {
  ProductSearchDto,
  SearchSuggestionsDto,
  CategorySearchDto,
  ProductDto,
  SearchPaginationDto,
  SearchFacetsDto,
  FacetValueDto,
  SuggestionDto,
  CategoryDto,
} from './dto/search.dto';

/**
 * Search Service
 * Provides advanced search functionality with personalization and caching
 * As specified in Section 7.3 of the design document
 */
@Injectable()
export class SearchService {
  private readonly logger = new Logger(SearchService.name);

  constructor(
    private readonly cacheRepository: EdgeCacheRepository,
    @Inject(CATALOG_CLIENT_TOKEN)
    private readonly catalogClient: ICatalogClient,
    @Inject(AI_ADVISE_CLIENT_TOKEN)
    private readonly aiAdviseClient: IAIAdviseClient,
    @Inject(USER_CLIENT_TOKEN)
    private readonly userClient: IUserClient,
  ) {}

  /**
   * Advanced product search with personalization
   */
  async searchProducts(
    userId: string,
    searchParams: {
      searchTerm?: string;
      category?: string;
      filters?: Record<string, any>;
      sort?: string;
      page?: number;
      size?: number;
      includeFacets?: boolean;
      personalize?: boolean;
    },
    idempotencyKey?: string,
  ): Promise<ProductSearchDto> {
    const searchId = idempotencyKey || `search_${Date.now()}_${Math.random().toString(36).substr(2, 9)}`;
    const startTime = Date.now();

    this.logger.log(`Executing advanced search: ${JSON.stringify(searchParams)} for user ${userId}`);

    // Build cache key
    const cacheKey = this.cacheRepository.buildCacheKey(
      'search',
      JSON.stringify(searchParams),
      userId,
    );

    // Check cache first
    const cached = await this.cacheRepository.getSnapshot(cacheKey);
    if (cached) {
      const cacheAge = Math.floor((Date.now() - new Date(cached.cachedAt).getTime()) / 1000);
      
      // Use cached results if fresh (< 60 seconds for search results)
      if (cacheAge < 60) {
        return {
          ...cached.payload,
          meta: {
            ...cached.payload.meta,
            cached: true,
            cacheAge,
          },
        };
      }
    }

    // Parallel execution of search and personalization data
    const [searchResults, userProfile, recommendations] = await Promise.allSettled([
      this.catalogClient.searchProducts({
        searchTerm: searchParams.searchTerm,
        category: searchParams.category,
        filters: searchParams.filters,
        sort: searchParams.sort,
        page: searchParams.page,
        size: searchParams.size,
      }),
      searchParams.personalize ? this.userClient.getProfile(userId) : Promise.resolve(null),
      searchParams.personalize
        ? this.aiAdviseClient.getRecommendations(userId, { persona: 'shopper' })
        : Promise.resolve(null),
    ]);

    // Process search results
    const searchData = searchResults.status === 'fulfilled' ? searchResults.value : null;
    const userPreferences =
      userProfile.status === 'fulfilled' && userProfile.value
        ? userProfile.value.preferences
        : {};
    const aiRecommendations =
      recommendations.status === 'fulfilled' && recommendations.value
        ? recommendations.value.recommendations
        : [];

    if (!searchData) {
      throw new Error('Search service unavailable');
    }

    // Enhance products with personalization
    const enhancedProducts: ProductDto[] = searchData.products.map((product: any) => ({
      ...product,
      personalizedScore: searchParams.personalize
        ? this.calculatePersonalizationScore(product, userPreferences, aiRecommendations)
        : undefined,
      isRecommended: aiRecommendations.some((rec: any) => rec.id === product.id),
    }));

    // Build facets with enhanced data
    const facets: SearchFacetsDto | undefined = searchParams.includeFacets
      ? this.buildEnhancedFacets(searchData.facets, searchParams.filters)
      : undefined;

    // Build response
    const response: ProductSearchDto = {
      products: enhancedProducts,
      pagination: {
        page: searchData.pagination.page,
        size: searchData.pagination.size,
        total: searchData.pagination.total,
        hasMore: searchData.pagination.hasMore,
        totalPages: Math.ceil(searchData.pagination.total / searchData.pagination.size),
      },
      facets,
      searchTerm: searchParams.searchTerm,
      appliedFilters: searchParams.filters,
      suggestions: this.generateSearchSuggestions(searchParams.searchTerm, searchData.products),
      personalization: searchParams.personalize
        ? {
            applied: true,
            scoringFactors: this.getPersonalizationFactors(userPreferences),
            recommendationInfluence: aiRecommendations.length > 0 ? 0.3 : 0,
          }
        : undefined,
      meta: {
        searchId,
        processingTime: Date.now() - startTime,
        cached: false,
        totalResults: searchData.pagination.total,
      },
    };

    // Cache the results
    await this.cacheRepository.storeSnapshot(cacheKey, response, 'search', 60);

    return response;
  }

  /**
   * Get search suggestions and autocomplete
   */
  async getSearchSuggestions(
    userId: string,
    query: string,
    options: {
      limit: number;
      includeCategories: boolean;
      includeBrands: boolean;
    },
  ): Promise<SearchSuggestionsDto> {
    const cacheKey = this.cacheRepository.buildCacheKey('suggestions', query.toLowerCase());

    // Check cache (longer TTL for suggestions)
    const cached = await this.cacheRepository.getSnapshot(cacheKey);
    if (cached && Math.floor((Date.now() - new Date(cached.cachedAt).getTime()) / 1000) < 300) {
      return cached.payload;
    }

    this.logger.log(`Generating search suggestions for query: "${query}"`);

    // Parallel fetch of suggestion sources
    const [searchResults, categories, userProfile] = await Promise.allSettled([
      this.catalogClient.searchProducts({
        searchTerm: query,
        size: 5, // Limited results for suggestions
      }),
      options.includeCategories ? this.catalogClient.getCategories() : Promise.resolve(null),
      this.userClient.getProfile(userId),
    ]);

    const suggestions: SuggestionDto[] = [];

    // Add product-based suggestions
    if (searchResults.status === 'fulfilled' && searchResults.value) {
      const productSuggestions = searchResults.value.products
        .slice(0, options.limit / 2)
        .map((product: any) => ({
          text: product.name,
          type: 'product' as const,
          resultCount: 1,
          metadata: {
            productId: product.id,
            category: product.category,
            price: product.price,
          },
        }));
      suggestions.push(...productSuggestions);
    }

    // Add category-based suggestions
    if (categories.status === 'fulfilled' && categories.value && options.includeCategories) {
      const categoryMatches = categories.value.categories
        .filter((cat: any) => cat.name.toLowerCase().includes(query.toLowerCase()))
        .slice(0, 3)
        .map((category: any) => ({
          text: category.name,
          type: 'category' as const,
          resultCount: category.productCount,
          metadata: {
            categoryId: category.id,
            slug: category.slug,
          },
        }));
      suggestions.push(...categoryMatches);
    }

    // Add query completion suggestions
    const queryCompletions = this.generateQueryCompletions(query, options.limit - suggestions.length);
    suggestions.push(...queryCompletions);

    // Get user's recent searches from preferences
    const recentSearches =
      userProfile.status === 'fulfilled' && userProfile.value
        ? userProfile.value.preferences?.recentSearches || []
        : [];

    const response: SearchSuggestionsDto = {
      suggestions: suggestions.slice(0, options.limit),
      query,
      popularSearches: this.getPopularSearches(),
      recentSearches: recentSearches.slice(0, 5),
      meta: {
        cached: false,
        generatedAt: new Date().toISOString(),
      },
    };

    // Cache suggestions
    await this.cacheRepository.storeSnapshot(cacheKey, response, 'suggestions', 300);

    return response;
  }

  /**
   * Get product categories with search-friendly navigation
   */
  async getCategories(
    userId: string,
    options: {
      parentId?: string;
      searchTerm?: string;
      includeCounts: boolean;
    },
  ): Promise<CategorySearchDto> {
    const cacheKey = this.cacheRepository.buildCacheKey(
      'categories',
      JSON.stringify(options),
    );

    // Check cache
    const cached = await this.cacheRepository.getSnapshot(cacheKey);
    if (cached && Math.floor((Date.now() - new Date(cached.cachedAt).getTime()) / 1000) < 300) {
      return cached.payload;
    }

    this.logger.log(`Fetching categories with options: ${JSON.stringify(options)}`);

    // Fetch categories from catalog service
    const categoriesResult = await this.catalogClient.getCategories();

    if (!categoriesResult) {
      throw new Error('Categories service unavailable');
    }

    // Filter and enhance categories
    let filteredCategories = categoriesResult.categories;

    // Apply parent filter
    if (options.parentId) {
      filteredCategories = filteredCategories.filter(
        (cat: any) => cat.parentId === options.parentId,
      );
    }

    // Apply search term filter
    if (options.searchTerm) {
      const searchLower = options.searchTerm.toLowerCase();
      filteredCategories = filteredCategories.filter((cat: any) =>
        cat.name.toLowerCase().includes(searchLower),
      );
    }

    // Build enhanced category data
    const enhancedCategories: CategoryDto[] = filteredCategories.map((category: any) => ({
      ...category,
      level: this.calculateCategoryLevel(category, categoriesResult.categories),
      path: this.buildCategoryPath(category, categoriesResult.categories),
    }));

    // Build breadcrumbs if parent is specified
    const breadcrumbs = options.parentId
      ? this.buildCategoryBreadcrumbs(options.parentId, categoriesResult.categories)
      : undefined;

    const response: CategorySearchDto = {
      categories: enhancedCategories,
      breadcrumbs,
      filters: {
        searchTerm: options.searchTerm,
        parentId: options.parentId,
      },
      meta: {
        totalCategories: enhancedCategories.length,
        cached: false,
      },
    };

    // Cache categories
    await this.cacheRepository.storeSnapshot(cacheKey, response, 'categories', 300);

    return response;
  }

  /**
   * Get personalized search recommendations
   */
  async getSearchRecommendations(
    userId: string,
    options: {
      context: string;
      category?: string;
      limit: number;
    },
  ): Promise<any> {
    const cacheKey = this.cacheRepository.buildCacheKey(
      'search_recommendations',
      JSON.stringify(options),
      userId,
    );

    // Check cache
    const cached = await this.cacheRepository.getSnapshot(cacheKey);
    if (cached && Math.floor((Date.now() - new Date(cached.cachedAt).getTime()) / 1000) < 180) {
      return cached.payload;
    }

    this.logger.log(`Getting search recommendations for context: ${options.context}`);

    // Parallel fetch of recommendation sources
    const [aiRecommendations, popularProducts, userProfile] = await Promise.allSettled([
      this.aiAdviseClient.getRecommendations(userId, {
        persona: 'search',
      }),
      this.catalogClient.getPopularProducts(options.limit),
      this.userClient.getProfile(userId),
    ]);

    // Process recommendations
    const recommendations = [];

    // Add AI-based recommendations
    if (aiRecommendations.status === 'fulfilled' && aiRecommendations.value) {
      recommendations.push(...aiRecommendations.value.recommendations.slice(0, options.limit / 2));
    }

    // Add popular products as fallback
    if (popularProducts.status === 'fulfilled' && popularProducts.value) {
      const remaining = options.limit - recommendations.length;
      recommendations.push(...popularProducts.value.products.slice(0, remaining));
    }

    // Add contextual search terms based on user preferences
    const userPreferences =
      userProfile.status === 'fulfilled' && userProfile.value
        ? userProfile.value.preferences
        : {};

    const suggestedSearches = this.generateContextualSearches(
      userPreferences,
      options.context,
      options.category,
    );

    const response = {
      recommendations: recommendations.slice(0, options.limit),
      suggestedSearches,
      context: options.context,
      personalizationLevel: aiRecommendations.status === 'fulfilled' ? 'HIGH' : 'FALLBACK',
      generatedAt: new Date().toISOString(),
    };

    // Cache recommendations
    await this.cacheRepository.storeSnapshot(cacheKey, response, 'search_recommendations', 180);

    return response;
  }

  /**
   * Get trending searches and popular products
   */
  async getTrendingSearches(
    userId: string,
    options: {
      period: string;
      category?: string;
      limit: number;
    },
  ): Promise<any> {
    const cacheKey = this.cacheRepository.buildCacheKey(
      'trending_searches',
      JSON.stringify(options),
    );

    // Check cache (trending data cached longer)
    const cached = await this.cacheRepository.getSnapshot(cacheKey);
    if (cached && Math.floor((Date.now() - new Date(cached.cachedAt).getTime()) / 1000) < 600) {
      return cached.payload;
    }

    this.logger.log(`Getting trending searches for period: ${options.period}`);

    // For now, return mock trending data
    // In a real implementation, this would query analytics/search logs
    const trendingSearches = this.getMockTrendingSearches(options.period, options.category);
    
    // Get popular products as trending products
    const popularProductsResult = await this.catalogClient.getPopularProducts(options.limit);
    const trendingProducts = popularProductsResult ? popularProductsResult.products : [];

    const response = {
      trendingSearches: trendingSearches.slice(0, options.limit),
      trendingProducts: trendingProducts.slice(0, options.limit),
      period: options.period,
      category: options.category,
      generatedAt: new Date().toISOString(),
      meta: {
        cached: false,
        dataSource: 'aggregated_analytics',
      },
    };

    // Cache trending data
    await this.cacheRepository.storeSnapshot(cacheKey, response, 'trending', 600);

    return response;
  }

  // Private helper methods

  private calculatePersonalizationScore(
    product: any,
    userPreferences: any,
    recommendations: any[],
  ): number {
    let score = 0.5; // Base score

    // Category preference boost
    if (userPreferences.favoriteCategories?.includes(product.category)) {
      score += 0.2;
    }

    // Price range preference
    if (userPreferences.priceRange) {
      const { min, max } = userPreferences.priceRange;
      if (product.price >= min && product.price <= max) {
        score += 0.15;
      }
    }

    // AI recommendation boost
    const recommendation = recommendations.find(rec => rec.id === product.id);
    if (recommendation) {
      score += recommendation.score * 0.3;
    }

    // Rating preference
    if (product.rating && product.rating >= (userPreferences.minRating || 3)) {
      score += 0.1;
    }

    return Math.min(1.0, Math.max(0.0, score));
  }

  private buildEnhancedFacets(facets: any, appliedFilters: any): SearchFacetsDto {
    const enhancedFacets: SearchFacetsDto = {};

    // Process each facet type with selection state
    if (facets) {
      Object.keys(facets).forEach(facetKey => {
        enhancedFacets[facetKey] = facets[facetKey].map((facetValue: any) => ({
          ...facetValue,
          selected: this.isFacetSelected(facetKey, facetValue.value, appliedFilters),
        }));
      });
    }

    return enhancedFacets;
  }

  private isFacetSelected(facetKey: string, value: string, appliedFilters: any): boolean {
    if (!appliedFilters) return false;
    
    const filterValue = appliedFilters[facetKey];
    if (Array.isArray(filterValue)) {
      return filterValue.includes(value);
    }
    return filterValue === value;
  }

  private generateSearchSuggestions(searchTerm: string | undefined, products: any[]): string[] {
    if (!searchTerm || products.length === 0) return [];

    const suggestions = new Set<string>();
    
    // Extract potential suggestions from product names and categories
    products.forEach(product => {
      if (product.name.toLowerCase().includes(searchTerm.toLowerCase())) {
        suggestions.add(product.name);
      }
      if (product.category.toLowerCase().includes(searchTerm.toLowerCase())) {
        suggestions.add(product.category);
      }
    });

    return Array.from(suggestions).slice(0, 5);
  }

  private getPersonalizationFactors(userPreferences: any): string[] {
    const factors = [];
    if (userPreferences.favoriteCategories?.length > 0) factors.push('category_preference');
    if (userPreferences.priceRange) factors.push('price_range');
    if (userPreferences.minRating) factors.push('rating_preference');
    if (userPreferences.favoriteBrands?.length > 0) factors.push('brand_preference');
    return factors;
  }

  private generateQueryCompletions(query: string, limit: number): SuggestionDto[] {
    // Mock query completions - in a real system, this would be based on search analytics
    const commonCompletions = [
      'skiing equipment',
      'snowboard gear',
      'winter jackets',
      'snow boots',
      'ski goggles',
      'thermal wear',
    ];

    return commonCompletions
      .filter(completion => completion.toLowerCase().startsWith(query.toLowerCase()))
      .slice(0, limit)
      .map(completion => ({
        text: completion,
        type: 'query' as const,
        score: 0.8,
      }));
  }

  private getPopularSearches(): string[] {
    // Mock popular searches - in a real system, this would be from analytics
    return [
      'ski equipment',
      'snowboard',
      'winter jacket',
      'snow boots',
      'ski poles',
      'goggles',
      'thermal underwear',
      'ski helmet',
    ];
  }

  private calculateCategoryLevel(category: any, allCategories: any[]): number {
    let level = 0;
    let currentCategory = category;
    
    while (currentCategory.parentId) {
      level++;
      currentCategory = allCategories.find(cat => cat.id === currentCategory.parentId);
      if (!currentCategory) break;
    }
    
    return level;
  }

  private buildCategoryPath(category: any, allCategories: any[]): string[] {
    const path = [category.name];
    let currentCategory = category;
    
    while (currentCategory.parentId) {
      const parent = allCategories.find(cat => cat.id === currentCategory.parentId);
      if (!parent) break;
      path.unshift(parent.name);
      currentCategory = parent;
    }
    
    return path;
  }

  private buildCategoryBreadcrumbs(categoryId: string, allCategories: any[]): CategoryDto[] {
    const breadcrumbs: CategoryDto[] = [];
    let currentCategory = allCategories.find(cat => cat.id === categoryId);
    
    while (currentCategory) {
      breadcrumbs.unshift({
        ...currentCategory,
        level: this.calculateCategoryLevel(currentCategory, allCategories),
        path: this.buildCategoryPath(currentCategory, allCategories),
      });
      
      currentCategory = currentCategory.parentId
        ? allCategories.find(cat => cat.id === currentCategory.parentId)
        : null;
    }
    
    return breadcrumbs;
  }

  private generateContextualSearches(
    userPreferences: any,
    context: string,
    category?: string,
  ): string[] {
    const suggestions = [];
    
    // Context-based suggestions
    if (context === 'homepage') {
      suggestions.push('new arrivals', 'bestsellers', 'sale items');
    } else if (context === 'category' && category) {
      suggestions.push(`${category} bestsellers`, `${category} on sale`, `new ${category}`);
    }
    
    // User preference based suggestions
    if (userPreferences.favoriteCategories) {
      userPreferences.favoriteCategories.forEach((cat: string) => {
        suggestions.push(`${cat} deals`, `${cat} accessories`);
      });
    }
    
    return suggestions.slice(0, 6);
  }

  private getMockTrendingSearches(period: string, category?: string): any[] {
    // Mock trending searches based on period
    const baseTrending = [
      { term: 'ski equipment', count: 1250, change: '+15%' },
      { term: 'snowboard gear', count: 980, change: '+8%' },
      { term: 'winter jackets', count: 756, change: '+22%' },
      { term: 'snow boots', count: 654, change: '+5%' },
      { term: 'thermal wear', count: 543, change: '+18%' },
    ];

    // Adjust based on period
    const periodMultiplier = period === '1h' ? 0.1 : period === '24h' ? 1 : period === '7d' ? 7 : 30;
    
    return baseTrending.map(item => ({
      ...item,
      count: Math.floor(item.count * periodMultiplier),
    }));
  }
}