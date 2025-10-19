import { Controller, Get, Query, Logger, HttpException, HttpStatus } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiQuery, ApiResponse } from '@nestjs/swagger';
import { Public } from '../auth/decorators/public.decorator';
import { SimpleProductsService } from '../services/simple-products.service';

export interface ProductSearchFilters {
  keyword?: string;
  category?: string;
  subcategory?: string;
  minPrice?: number;
  maxPrice?: number;
  inStockOnly?: boolean;
  saleOnly?: boolean;
  sortBy?: 'default' | 'price_low' | 'price_high' | 'name' | 'popularity';
  page?: number;
  size?: number;
}

export interface ProductListItem {
  sku: string;
  name: string;
  price: number;
  originalPrice?: number;
  imageUrl?: string;
  category: string;
  subcategory?: string;
  brand?: string;
  inStock: boolean;
  availableQuantity: number;
  tags: string[];
  isOnSale: boolean;
  saleEndDate?: string;
}

export interface ProductSearchResponse {
  products: ProductListItem[];
  totalCount: number;
  currentPage: number;
  totalPages: number;
  filters: {
    categories: Array<{ name: string; count: number }>;
    brands: Array<{ name: string; count: number }>;
    priceRange: { min: number; max: number };
  };
}

@Controller('api/v1/products')
@ApiTags('Products')
@Public()
export class ProductsController {
  private readonly logger = new Logger(ProductsController.name);

  constructor(private readonly productsService: SimpleProductsService) {}

  @Get()
  @ApiOperation({ 
    summary: 'Search products',
    description: 'Search and filter products with pagination support'
  })
  @ApiQuery({ name: 'keyword', required: false, description: 'Search keyword' })
  @ApiQuery({ name: 'category', required: false, description: 'Main category filter' })
  @ApiQuery({ name: 'subcategory', required: false, description: 'Subcategory filter' })
  @ApiQuery({ name: 'minPrice', required: false, type: Number, description: 'Minimum price filter' })
  @ApiQuery({ name: 'maxPrice', required: false, type: Number, description: 'Maximum price filter' })
  @ApiQuery({ name: 'inStockOnly', required: false, type: Boolean, description: 'Show only in-stock items' })
  @ApiQuery({ name: 'saleOnly', required: false, type: Boolean, description: 'Show only sale items' })
  @ApiQuery({ name: 'sortBy', required: false, enum: ['default', 'price_low', 'price_high', 'name', 'popularity'], description: 'Sort order' })
  @ApiQuery({ name: 'page', required: false, type: Number, description: 'Page number (0-based)' })
  @ApiQuery({ name: 'size', required: false, type: Number, description: 'Page size (max 100)' })
  @ApiResponse({ 
    status: 200, 
    description: 'Products retrieved successfully',
    schema: {
      type: 'object',
      properties: {
        products: {
          type: 'array',
          items: {
            type: 'object',
            properties: {
              sku: { type: 'string' },
              name: { type: 'string' },
              price: { type: 'number' },
              originalPrice: { type: 'number' },
              imageUrl: { type: 'string' },
              category: { type: 'string' },
              subcategory: { type: 'string' },
              brand: { type: 'string' },
              inStock: { type: 'boolean' },
              availableQuantity: { type: 'number' },
              tags: { type: 'array', items: { type: 'string' } },
              isOnSale: { type: 'boolean' },
              saleEndDate: { type: 'string', format: 'date-time' }
            }
          }
        },
        totalCount: { type: 'number' },
        currentPage: { type: 'number' },
        totalPages: { type: 'number' },
        filters: {
          type: 'object',
          properties: {
            categories: {
              type: 'array',
              items: {
                type: 'object',
                properties: {
                  name: { type: 'string' },
                  count: { type: 'number' }
                }
              }
            },
            brands: {
              type: 'array',
              items: {
                type: 'object',
                properties: {
                  name: { type: 'string' },
                  count: { type: 'number' }
                }
              }
            },
            priceRange: {
              type: 'object',
              properties: {
                min: { type: 'number' },
                max: { type: 'number' }
              }
            }
          }
        }
      }
    }
  })
  @ApiResponse({ status: 400, description: 'Invalid query parameters' })
  @ApiResponse({ status: 500, description: 'Internal server error' })
  async searchProducts(
    @Query('keyword') keyword?: string,
    @Query('category') category?: string,
    @Query('subcategory') subcategory?: string,
    @Query('minPrice') minPrice?: string,
    @Query('maxPrice') maxPrice?: string,
    @Query('inStockOnly') inStockOnly?: string,
    @Query('saleOnly') saleOnly?: string,
    @Query('sortBy') sortBy?: string,
    @Query('page') page?: string,
    @Query('size') size?: string,
  ): Promise<ProductSearchResponse> {
    try {
      // Validate and parse query parameters
      const filters: ProductSearchFilters = {
        keyword: keyword?.trim() || undefined,
        category: category?.trim() || undefined,
        subcategory: subcategory?.trim() || undefined,
        minPrice: minPrice ? parseFloat(minPrice) : undefined,
        maxPrice: maxPrice ? parseFloat(maxPrice) : undefined,
        inStockOnly: inStockOnly === 'true',
        saleOnly: saleOnly === 'true',
        sortBy: (sortBy as any) || 'default',
        page: page ? Math.max(0, parseInt(page)) : 0,
        size: size ? Math.min(100, Math.max(1, parseInt(size))) : 20,
      };

      // Validate price range
      if (filters.minPrice !== undefined && filters.minPrice < 0) {
        throw new HttpException('Minimum price must be non-negative', HttpStatus.BAD_REQUEST);
      }
      if (filters.maxPrice !== undefined && filters.maxPrice < 0) {
        throw new HttpException('Maximum price must be non-negative', HttpStatus.BAD_REQUEST);
      }
      if (
        filters.minPrice !== undefined && 
        filters.maxPrice !== undefined && 
        filters.minPrice > filters.maxPrice
      ) {
        throw new HttpException('Minimum price cannot be greater than maximum price', HttpStatus.BAD_REQUEST);
      }

      this.logger.debug(`Searching products with filters: ${JSON.stringify(filters)}`);

      const result = await this.productsService.searchProducts(filters);
      
      this.logger.debug(`Found ${result.totalCount} products matching filters`);
      
      return result;

    } catch (error) {
      if (error instanceof HttpException) {
        throw error;
      }
      
      this.logger.error(`Failed to search products: ${error.message}`, error.stack);
      throw new HttpException(
        'Failed to search products',
        HttpStatus.INTERNAL_SERVER_ERROR,
      );
    }
  }

  @Get('categories')
  @ApiOperation({ 
    summary: 'Get product categories',
    description: 'Retrieve available product categories with product counts'
  })
  @ApiResponse({ 
    status: 200, 
    description: 'Categories retrieved successfully',
    schema: {
      type: 'object',
      properties: {
        categories: {
          type: 'array',
          items: {
            type: 'object',
            properties: {
              name: { type: 'string' },
              displayName: { type: 'string' },
              productCount: { type: 'number' },
              subcategories: {
                type: 'array',
                items: {
                  type: 'object',
                  properties: {
                    name: { type: 'string' },
                    displayName: { type: 'string' },
                    productCount: { type: 'number' }
                  }
                }
              }
            }
          }
        }
      }
    }
  })
  async getCategories(): Promise<{
    categories: Array<{
      name: string;
      displayName: string;
      productCount: number;
      subcategories: Array<{
        name: string;
        displayName: string;
        productCount: number;
      }>;
    }>;
  }> {
    try {
      this.logger.debug('Fetching product categories');
      
      const result = await this.productsService.getCategories();
      
      this.logger.debug(`Retrieved ${result.categories.length} categories`);
      
      return result;

    } catch (error) {
      this.logger.error(`Failed to fetch categories: ${error.message}`, error.stack);
      throw new HttpException(
        'Failed to fetch categories',
        HttpStatus.INTERNAL_SERVER_ERROR,
      );
    }
  }
}