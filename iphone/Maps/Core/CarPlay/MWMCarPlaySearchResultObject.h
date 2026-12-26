NS_ASSUME_NONNULL_BEGIN

@interface MWMCarPlaySearchResultObject : NSObject
@property(strong, nonatomic, readonly) NSString * title;
@property(strong, nonatomic, readonly) NSString * address;
/// Second line of a result: the distance first, as in Android Auto, then the address.
@property(strong, nonatomic, readonly) NSString * detail;
@property(assign, nonatomic, readonly) CLLocationCoordinate2D coordinate;
@property(assign, nonatomic, readonly) CGPoint mercatorPoint;

- (nullable instancetype)initForRow:(NSInteger)row;
@end

NS_ASSUME_NONNULL_END
