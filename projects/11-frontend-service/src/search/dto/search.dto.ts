import { ApiProperty } from '@nestjs/swagger';
import { IsOptional, IsString, IsNumber, IsBoolean, Min, Max } from 'class-validator';

/**
 * Product search response DTO
 */
export class ProductDto {
  @ApiProperty({ description: 'Product ID' })
  id: string;

  @ApiProperty({ description: 'Product name' })
  name: string;

  @ApiProperty({ description: 'Product description' })
  description: string;

  @ApiProperty({ description: 'Product price' })
  price: number;

  @ApiProperty({ description: 'Product category' })
  category: string;

  @ApiProperty({ description: 'Product image URL', required: false })
  imageUrl?: string;

  @ApiProperty({ description: 'Product availability status' })
  availability: 'IN_STOCK' | 'OUT_OF_STOCK' | 'LIMITED';

  @ApiProperty({ description: 'Product rating', required: false })
  rating?: number;

  @ApiProperty({ description: 'Number of reviews', required: false })
  reviewCount?: number;

  @ApiProperty({ description: 'Personalization score', required: false })
  personalizedScore?: number;

  @ApiProperty({ description: 'Is recommended for user', required: false })
  isRecommended?: boolean;

  @ApiProperty({ description: 'Brand name', required: false })
  brand?: string;

  @ApiProperty({ description: 'Product tags', required: false })
  tags?: string[];
}

/**
 * Search pagination DTO
 */
export class SearchPaginationDto {
  @ApiProperty({ description: 'Current page number' })
  page: number;

  @ApiProperty({ description: 'Results per page' })
  size: number;

  @ApiProperty({ description: 'Total number of results' })
  total: number;

  @ApiProperty({ description: 'Whether there are more results' })
  hasMore: boolean;

  @ApiProperty({ description: 'Total number of pages' })
  totalPages: number;
}

/**
 * Search facet value DTO
 */
export class FacetValueDto {
  @ApiProperty({ description: 'Facet value' })
  value: string;

  @ApiProperty({ description: 'Number of products with this value' })
  count: number;

  @ApiProperty({ description: 'Whether this facet is currently selected' })
  selected?: boolean;
}

/**
 * Search facets DTO
 */
export class SearchFacetsDto {
  @ApiProperty({ description: 'Category facets', type: [FacetValueDto] })
  categories?: FacetValueDto[];

  @ApiProperty({ description: 'Brand facets', type: [FacetValueDto] })
  brands?: FacetValueDto[];

  @ApiProperty({ description: 'Price range facets', type: [FacetValueDto] })
  priceRanges?: FacetValueDto[];

  @ApiProperty({ description: 'Rating facets', type: [FacetValueDto] })
  ratings?: FacetValueDto[];

  @ApiProperty({ description: 'Availability facets', type: [FacetValueDto] })
  availability?: FacetValueDto[];

  // Additional dynamic facets
  [key: string]: FacetValueDto[] | undefined;
}

/**
 * Product search result DTO
 */
export class ProductSearchDto {
  @ApiProperty({ description: 'Search results', type: [ProductDto] })
  products: ProductDto[];

  @ApiProperty({ description: 'Pagination information', type: SearchPaginationDto })
  pagination: SearchPaginationDto;

  @ApiProperty({ description: 'Search facets for filtering', type: SearchFacetsDto })
  facets?: SearchFacetsDto;

  @ApiProperty({ description: 'Original search term' })
  searchTerm?: string;

  @ApiProperty({ description: 'Applied filters' })
  appliedFilters?: Record<string, any>;

  @ApiProperty({ description: 'Search suggestions for better results' })
  suggestions?: string[];

  @ApiProperty({ description: 'Personalization information' })
  personalization?: {
    applied: boolean;
    scoringFactors: string[];
    recommendationInfluence: number;
  };

  @ApiProperty({ description: 'Search metadata' })
  meta: {
    searchId: string;
    processingTime: number;
    cached: boolean;
    totalResults: number;
  };
}

/**
 * Search suggestion DTO
 */
export class SuggestionDto {
  @ApiProperty({ description: 'Suggestion text' })
  text: string;

  @ApiProperty({ description: 'Suggestion type (product|category|brand|query)' })
  type: 'product' | 'category' | 'brand' | 'query';

  @ApiProperty({ description: 'Number of expected results' })
  resultCount?: number;

  @ApiProperty({ description: 'Suggestion relevance score' })
  score?: number;

  @ApiProperty({ description: 'Associated category or brand info' })
  metadata?: Record<string, any>;
}

/**
 * Search suggestions response DTO
 */
export class SearchSuggestionsDto {
  @ApiProperty({ description: 'List of suggestions', type: [SuggestionDto] })
  suggestions: SuggestionDto[];

  @ApiProperty({ description: 'Original query' })
  query: string;

  @ApiProperty({ description: 'Popular searches' })
  popularSearches?: string[];

  @ApiProperty({ description: 'Recent user searches' })
  recentSearches?: string[];

  @ApiProperty({ description: 'Response metadata' })
  meta: {
    cached: boolean;
    generatedAt: string;
  };
}

/**
 * Category DTO
 */
export class CategoryDto {
  @ApiProperty({ description: 'Category ID' })
  id: string;

  @ApiProperty({ description: 'Category name' })
  name: string;

  @ApiProperty({ description: 'Category slug' })
  slug: string;

  @ApiProperty({ description: 'Parent category ID' })
  parentId?: string;

  @ApiProperty({ description: 'Product count in category' })
  productCount: number;

  @ApiProperty({ description: 'Subcategories', type: [CategoryDto] })
  children?: CategoryDto[];

  @ApiProperty({ description: 'Category level in hierarchy' })
  level: number;

  @ApiProperty({ description: 'Category path from root' })
  path: string[];
}

/**
 * Categories search response DTO
 */
export class CategorySearchDto {
  @ApiProperty({ description: 'List of categories', type: [CategoryDto] })
  categories: CategoryDto[];

  @ApiProperty({ description: 'Category hierarchy breadcrumbs' })
  breadcrumbs?: CategoryDto[];

  @ApiProperty({ description: 'Category search filters applied' })
  filters?: {
    searchTerm?: string;
    parentId?: string;
  };

  @ApiProperty({ description: 'Response metadata' })
  meta: {
    totalCategories: number;
    cached: boolean;
  };
}

/**
 * Search filters DTO for requests
 */
export class SearchFiltersDto {
  @ApiProperty({ description: 'Minimum price', required: false })
  @IsOptional()
  @IsNumber()
  @Min(0)
  priceMin?: number;

  @ApiProperty({ description: 'Maximum price', required: false })
  @IsOptional()
  @IsNumber()
  @Min(0)
  priceMax?: number;

  @ApiProperty({ description: 'Brand names', required: false })
  @IsOptional()
  @IsString({ each: true })
  brands?: string[];

  @ApiProperty({ description: 'Minimum rating', required: false })
  @IsOptional()
  @IsNumber()
  @Min(0)
  @Max(5)
  minRating?: number;

  @ApiProperty({ description: 'Availability filter', required: false })
  @IsOptional()
  @IsString()
  availability?: 'IN_STOCK' | 'OUT_OF_STOCK' | 'LIMITED' | 'ALL';

  @ApiProperty({ description: 'Product tags', required: false })
  @IsOptional()
  @IsString({ each: true })
  tags?: string[];
}

/**
 * Advanced search request DTO
 */
export class AdvancedSearchRequestDto {
  @ApiProperty({ description: 'Search term', required: false })
  @IsOptional()
  @IsString()
  searchTerm?: string;

  @ApiProperty({ description: 'Category filter', required: false })
  @IsOptional()
  @IsString()
  category?: string;

  @ApiProperty({ description: 'Search filters', required: false })
  @IsOptional()
  filters?: SearchFiltersDto;

  @ApiProperty({ description: 'Sort order', required: false })
  @IsOptional()
  @IsString()
  sort?: string;

  @ApiProperty({ description: 'Page number', required: false })
  @IsOptional()
  @IsNumber()
  @Min(1)
  page?: number;

  @ApiProperty({ description: 'Results per page', required: false })
  @IsOptional()
  @IsNumber()
  @Min(1)
  @Max(100)
  size?: number;

  @ApiProperty({ description: 'Include facets', required: false })
  @IsOptional()
  @IsBoolean()
  includeFacets?: boolean;

  @ApiProperty({ description: 'Apply personalization', required: false })
  @IsOptional()
  @IsBoolean()
  personalize?: boolean;
}