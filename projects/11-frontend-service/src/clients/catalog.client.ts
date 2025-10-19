import { Injectable, Logger, HttpException, HttpStatus } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { ICatalogClient } from './downstream-client.interface';
import { CircuitBreakerService } from '../resilience/circuit-breaker.service';
import { RetryService } from '../resilience/retry.service';
import { FallbackService } from '../resilience/fallback.service';

@Injectable()
export class CatalogServiceClient implements ICatalogClient {
  private readonly logger = new Logger(CatalogServiceClient.name);
  private readonly baseUrl: string;
  private readonly timeout: number;

  constructor(
    private readonly configService: ConfigService,
    private readonly circuitBreaker: CircuitBreakerService,
    private readonly retryService: RetryService,
    private readonly fallbackService: FallbackService,
  ) {
    this.baseUrl = this.configService.get<string>('CATALOG_SERVICE_URL', 'http://catalog:8080');
    this.timeout = this.configService.get<number>('CATALOG_TIMEOUT_MS', 2000);
  }

  async searchProducts(query: {
    searchTerm?: string;
    category?: string;
    filters?: Record<string, any>;
    sort?: string;
    page?: number;
    size?: number;
  }): Promise<{
    products: Array<{
      id: string;
      name: string;
      description: string;
      price: number;
      category: string;
      imageUrl?: string;
      availability: 'IN_STOCK' | 'OUT_OF_STOCK' | 'LIMITED';
      rating?: number;
      reviewCount?: number;
    }>;
    pagination: {
      page: number;
      size: number;
      total: number;
      hasMore: boolean;
    };
    facets?: Record<string, Array<{ value: string; count: number }>>;
  }> {
    const operation = async () => {
      try {
        this.logger.debug(`Searching products with query: ${JSON.stringify(query)}`);
        
        const searchParams = new URLSearchParams();
        if (query.searchTerm) searchParams.append('q', query.searchTerm);
        if (query.category) searchParams.append('category', query.category);
        if (query.sort) searchParams.append('sort', query.sort);
        if (query.page) searchParams.append('page', query.page.toString());
        if (query.size) searchParams.append('size', query.size.toString());
        
        // Add filters as query parameters
        if (query.filters) {
          Object.entries(query.filters).forEach(([key, value]) => {
            searchParams.append(`filter.${key}`, String(value));
          });
        }

        const response = await fetch(`${this.baseUrl}/api/v1/products/search?${searchParams}`, {
          method: 'GET',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': 'frontend-bff/1.0.0',
            'X-Service-Name': 'frontend-service',
          },
          signal: AbortSignal.timeout(this.timeout),
        });

        if (!response.ok) {
          throw new HttpException(
            `Catalog service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        const data = await response.json();
        
        this.logger.debug(`Successfully searched products: ${data.products?.length || 0} results`);
        
        return {
          products: data.products || [],
          pagination: {
            page: data.pagination?.page || 1,
            size: data.pagination?.size || 20,
            total: data.pagination?.total || 0,
            hasMore: data.pagination?.hasMore || false,
          },
          facets: data.facets || {},
        };

      } catch (error) {
        this.logger.error(`Failed to search products: ${error.message}`);
        throw error;
      }
    };

    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('catalog', operation);

    const retryOperation = () =>
      this.retryService.execute(
        circuitBreakerOperation,
        {
          maxAttempts: 3,
          delays: [100, 300, 700],
          jitter: true,
        },
      );

    try {
      return await retryOperation();
    } catch (error) {
      // Apply fallback pattern for search
      this.logger.warn('Using fallback for product search');
      return this.getFallbackSearchResults(query);
    }
  }

  async getProductDetails(productId: string): Promise<{
    id: string;
    name: string;
    description: string;
    longDescription?: string;
    price: number;
    category: string;
    images: string[];
    specifications: Record<string, any>;
    variants?: Array<{
      id: string;
      name: string;
      price: number;
      attributes: Record<string, string>;
    }>;
    availability: 'IN_STOCK' | 'OUT_OF_STOCK' | 'LIMITED';
    rating?: number;
    reviewCount?: number;
  }> {
    const operation = async () => {
      try {
        this.logger.debug(`Fetching product details for ID: ${productId}`);
        
        const response = await fetch(`${this.baseUrl}/api/v1/products/${productId}`, {
          method: 'GET',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': 'frontend-bff/1.0.0',
            'X-Service-Name': 'frontend-service',
          },
          signal: AbortSignal.timeout(this.timeout),
        });

        if (!response.ok) {
          if (response.status === 404) {
            throw new HttpException('Product not found', HttpStatus.NOT_FOUND);
          }
          throw new HttpException(
            `Catalog service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        const data = await response.json();
        
        this.logger.debug(`Successfully fetched product details: ${productId}`);
        
        return {
          id: data.id,
          name: data.name,
          description: data.description,
          longDescription: data.longDescription,
          price: data.price,
          category: data.category,
          images: data.images || [],
          specifications: data.specifications || {},
          variants: data.variants || [],
          availability: data.availability || 'OUT_OF_STOCK',
          rating: data.rating,
          reviewCount: data.reviewCount,
        };

      } catch (error) {
        this.logger.error(`Failed to fetch product details for ${productId}: ${error.message}`);
        throw error;
      }
    };

    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('catalog', operation);

    const retryOperation = () =>
      this.retryService.execute(
        circuitBreakerOperation,
        {
          maxAttempts: 3,
          delays: [100, 300, 700],
          jitter: true,
        },
      );

    try {
      return await retryOperation();
    } catch (error) {
      // For product details, we might want to fail rather than return fallback
      // unless it's a cached version
      throw error;
    }
  }

  async getCategories(): Promise<{
    categories: Array<{
      id: string;
      name: string;
      slug: string;
      parentId?: string;
      productCount: number;
      children?: Array<{
        id: string;
        name: string;
        slug: string;
        productCount: number;
      }>;
    }>;
  }> {
    const operation = async () => {
      try {
        this.logger.debug('Fetching product categories');
        
        const response = await fetch(`${this.baseUrl}/api/v1/categories`, {
          method: 'GET',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': 'frontend-bff/1.0.0',
            'X-Service-Name': 'frontend-service',
          },
          signal: AbortSignal.timeout(this.timeout),
        });

        if (!response.ok) {
          throw new HttpException(
            `Catalog service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        const data = await response.json();
        
        this.logger.debug(`Successfully fetched ${data.categories?.length || 0} categories`);
        
        return {
          categories: data.categories || [],
        };

      } catch (error) {
        this.logger.error(`Failed to fetch categories: ${error.message}`);
        throw error;
      }
    };

    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('catalog', operation);

    const retryOperation = () =>
      this.retryService.execute(
        circuitBreakerOperation,
        {
          maxAttempts: 3,
          delays: [100, 300, 700],
          jitter: true,
        },
      );

    try {
      return await retryOperation();
    } catch (error) {
      // Return fallback categories
      this.logger.warn('Using fallback for categories');
      return this.getFallbackCategories();
    }
  }

  async getPopularProducts(limit: number = 10): Promise<{
    products: Array<{
      id: string;
      name: string;
      price: number;
      imageUrl?: string;
      popularity: number;
    }>;
  }> {
    const operation = async () => {
      try {
        this.logger.debug(`Fetching popular products, limit: ${limit}`);
        
        const response = await fetch(`${this.baseUrl}/api/v1/products/popular?limit=${limit}`, {
          method: 'GET',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': 'frontend-bff/1.0.0',
            'X-Service-Name': 'frontend-service',
          },
          signal: AbortSignal.timeout(this.timeout),
        });

        if (!response.ok) {
          throw new HttpException(
            `Catalog service error: ${response.status}`,
            HttpStatus.BAD_GATEWAY,
          );
        }

        const data = await response.json();
        
        this.logger.debug(`Successfully fetched ${data.products?.length || 0} popular products`);
        
        return {
          products: data.products || [],
        };

      } catch (error) {
        this.logger.error(`Failed to fetch popular products: ${error.message}`);
        throw error;
      }
    };

    const circuitBreakerOperation = () => 
      this.circuitBreaker.execute('catalog', operation);

    const retryOperation = () =>
      this.retryService.execute(
        circuitBreakerOperation,
        {
          maxAttempts: 3,
          delays: [100, 300, 700],
          jitter: true,
        },
      );

    try {
      return await retryOperation();
    } catch (error) {
      // Return fallback popular products
      this.logger.warn('Using fallback for popular products');
      return this.getFallbackPopularProducts();
    }
  }

  private getFallbackSearchResults(query: any): any {
    return {
      products: [
        {
          id: 'fallback-1',
          name: 'Winter Ski Jacket',
          description: 'Premium winter ski jacket',
          price: 299.99,
          category: 'skiing',
          availability: 'IN_STOCK' as const,
          rating: 4.5,
          reviewCount: 120,
        },
        {
          id: 'fallback-2',
          name: 'Professional Ski Boots',
          description: 'High-performance ski boots',
          price: 599.99,
          category: 'skiing',
          availability: 'LIMITED' as const,
          rating: 4.8,
          reviewCount: 89,
        },
      ],
      pagination: {
        page: 1,
        size: 20,
        total: 2,
        hasMore: false,
      },
      facets: {},
    };
  }

  private getFallbackCategories(): any {
    return {
      categories: [
        {
          id: 'skiing',
          name: 'Skiing',
          slug: 'skiing',
          productCount: 150,
          children: [
            { id: 'ski-jackets', name: 'Ski Jackets', slug: 'ski-jackets', productCount: 45 },
            { id: 'ski-boots', name: 'Ski Boots', slug: 'ski-boots', productCount: 32 },
          ],
        },
        {
          id: 'snowboarding',
          name: 'Snowboarding',
          slug: 'snowboarding',
          productCount: 98,
          children: [
            { id: 'snowboards', name: 'Snowboards', slug: 'snowboards', productCount: 28 },
            { id: 'snowboard-boots', name: 'Snowboard Boots', slug: 'snowboard-boots', productCount: 25 },
          ],
        },
      ],
    };
  }

  private getFallbackPopularProducts(): any {
    return {
      products: [
        {
          id: 'popular-1',
          name: 'Best Selling Ski Jacket',
          price: 249.99,
          popularity: 95,
        },
        {
          id: 'popular-2',
          name: 'Popular Ski Goggles',
          price: 129.99,
          popularity: 88,
        },
      ],
    };
  }
}